package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CancellationException
import java.util.UUID

/**
 * App-owned WorkManager outcome classification used by [WorkerOperationTelemetry]
 * so telemetry emission never inspects WorkManager's library-group-restricted
 * `ListenableWorker.Result` subclasses (ENC-852).
 */
internal enum class WorkerResultKind {
    SUCCESS,
    RETRY,
    FAILURE,
}

/**
 * Failure context captured at a worker failure site and consumed once by
 * the worker-boundary emission wrapper (ENC-834, generalized ENC-842).
 * [throwable] is the real failure cause where the site has one; null where
 * the outcome collapses failure to a bounded token (the emission path
 * synthesizes a bounded `IllegalStateException` for terminal recording
 * only). [boundedMessage] carries only error-type codes/tokens/counts —
 * never raw exception text, paths, ids, or URLs.
 */
internal data class WorkerFailureContext(
    val errorType: OperationErrorType,
    val boundedMessage: String,
    val throwable: Throwable? = null,
) {
    companion object {
        /** Bounded "<code> after N attempts" context for attempt-based retries. */
        fun forAttempt(
            errorType: OperationErrorType,
            runAttemptCount: Int,
            throwable: Throwable? = null,
        ): WorkerFailureContext = WorkerFailureContext(errorType, "${errorType.code} after ${runAttemptCount + 1} attempts", throwable)

        /** Bounded "<code> failures=N" context for collected-failure outcomes. */
        fun forFailureCount(
            errorType: OperationErrorType,
            failureCount: Int,
            throwable: Throwable? = null,
        ): WorkerFailureContext = WorkerFailureContext(errorType, "${errorType.code} failures=$failureCount", throwable)
    }
}

/** Bundled local/Crashlytics record for terminal worker failures (ENC-1283). */
internal data class TerminalFailureRecord(
    val message: String,
    val throwable: Throwable,
)

/**
 * Centralized operation-outcome emission for `:core:infrastructure:data`.
 * Worker entry point ([emitForResult]): called exactly once per `doWork()`
 * invocation by the worker wrapper — never per item, never per retry.
 * Terminal (exceptional) failures additionally record through
 * [LoggingPort.recordExceptionalFailure] exactly once; expected failures
 * never record there.
 */
internal object WorkerOperationTelemetry {
    suspend fun emit(
        emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        logger: LoggingPort,
        tag: String,
        outcome: OperationOutcome,
        terminalFailure: TerminalFailureRecord? = null,
    ) {
        if (terminalFailure != null) {
            try {
                logger.recordExceptionalFailure(
                    tag,
                    terminalFailure.message,
                    terminalFailure.throwable,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                warnSafely(logger, tag, "Failed to record exceptional failure: ${t::class.simpleName}")
            }
        }
        suspendRunCatching {
            emitOperationOutcomeUseCase(outcome)
        }.exceptionOrNull()?.let { failure ->
            warnSafely(logger, tag, "Failed to emit operation outcome: ${failure::class.simpleName}")
        }
    }

    private fun warnSafely(
        logger: LoggingPort,
        tag: String,
        message: String,
    ) {
        try {
            logger.warning(tag, message)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Secondary logging failure: emission already failed; swallow.
        }
    }

    // ENC-943 (LongParameterList, 11 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    suspend fun emitForResult(
        emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        logger: LoggingPort,
        tag: String,
        operationName: String,
        resultKind: WorkerResultKind,
        startedMs: Long,
        nowMs: Long,
        retryAttempt: Int,
        pendingFailure: WorkerFailureContext?,
        retryFallbackMessage: String,
        failureFallbackMessage: String,
    ) {
        val latencyMs = (nowMs - startedMs).coerceAtLeast(0L)
        val outcome =
            when (resultKind) {
                WorkerResultKind.SUCCESS ->
                    if (pendingFailure == null) {
                        OperationOutcome(
                            eventId = TelemetryEventId(UUID.randomUUID().toString()),
                            timestampMs = nowMs,
                            operationName = OperationName(operationName),
                            outcome = OperationOutcomeKind.SUCCESS,
                            latencyMs = latencyMs,
                            retryAttempt = retryAttempt,
                        )
                    } else {
                        expectedFailureOutcome(operationName, nowMs, latencyMs, retryAttempt, pendingFailure)
                    }
                WorkerResultKind.RETRY ->
                    retryFailureOutcome(
                        operationName = operationName,
                        nowMs = nowMs,
                        latencyMs = latencyMs,
                        retryAttempt = retryAttempt,
                        pendingFailure = pendingFailure,
                        retryFallbackMessage = retryFallbackMessage,
                    )
                WorkerResultKind.FAILURE -> {
                    val failure =
                        pendingFailure
                            ?: WorkerFailureContext(OperationErrorType.UNKNOWN, failureFallbackMessage)
                    exceptionalFailureOutcome(operationName, nowMs, latencyMs, retryAttempt, failure)
                }
            }
        val terminalFailure =
            if (resultKind == WorkerResultKind.FAILURE) {
                val message = pendingFailure?.boundedMessage ?: failureFallbackMessage
                TerminalFailureRecord(
                    message = message,
                    throwable = pendingFailure?.throwable ?: IllegalStateException(message),
                )
            } else {
                null
            }
        emit(
            emitOperationOutcomeUseCase = emitOperationOutcomeUseCase,
            logger = logger,
            tag = tag,
            outcome = outcome,
            terminalFailure = terminalFailure,
        )
    }

    // ENC-1283 (LongParameterList, 6 params): keeps retry fallback normalization separate from emitForResult.
    @Suppress("LongParameterList")
    private fun retryFailureOutcome(
        operationName: String,
        nowMs: Long,
        latencyMs: Long,
        retryAttempt: Int,
        pendingFailure: WorkerFailureContext?,
        retryFallbackMessage: String,
    ): OperationOutcome {
        val failure =
            pendingFailure
                ?: WorkerFailureContext(OperationErrorType.TRANSIENT_RETRY, retryFallbackMessage)
        val expectedErrorType =
            if (failure.errorType.failureClass == FailureClassification.EXPECTED) {
                failure.errorType
            } else {
                OperationErrorType.TRANSIENT_RETRY
            }
        return expectedFailureOutcome(
            operationName,
            nowMs,
            latencyMs,
            retryAttempt,
            failure.copy(errorType = expectedErrorType),
        )
    }

    private fun exceptionalFailureOutcome(
        operationName: String,
        nowMs: Long,
        latencyMs: Long,
        retryAttempt: Int,
        failure: WorkerFailureContext,
    ): OperationOutcome {
        val exceptionalErrorType =
            if (failure.errorType.failureClass == FailureClassification.EXCEPTIONAL) {
                failure.errorType
            } else {
                OperationErrorType.UNEXPECTED_FAILURE
            }
        return OperationOutcome(
            eventId = TelemetryEventId(UUID.randomUUID().toString()),
            timestampMs = nowMs,
            operationName = OperationName(operationName),
            outcome = OperationOutcomeKind.FAILURE,
            errorType = exceptionalErrorType,
            latencyMs = latencyMs,
            retryAttempt = retryAttempt,
            isTerminal = true,
        )
    }

    internal fun expectedFailureOutcome(
        operationName: String,
        nowMs: Long,
        latencyMs: Long? = null,
        retryAttempt: Int? = null,
        failure: WorkerFailureContext,
    ): OperationOutcome {
        require(failure.errorType.failureClass == FailureClassification.EXPECTED) {
            "expectedFailureOutcome requires an EXPECTED errorType, got ${failure.errorType}"
        }
        return OperationOutcome(
            eventId = TelemetryEventId(UUID.randomUUID().toString()),
            timestampMs = nowMs,
            operationName = OperationName(operationName),
            outcome = OperationOutcomeKind.FAILURE,
            errorType = failure.errorType,
            latencyMs = latencyMs,
            retryAttempt = retryAttempt,
            isTerminal = false,
        )
    }
}
