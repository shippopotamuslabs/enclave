package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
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

/**
 * Centralized operation-outcome emission for `:core:infrastructure:data`
 * workers (ENC-834 download workers, ENC-842 sync/cac/profile workers).
 * Called exactly once per `doWork()` invocation by the worker wrapper —
 * never per item, never per retry. Terminal (exceptional) failures
 * additionally record through [LoggingPort.recordExceptionalFailure]
 * exactly once; expected failures never record there.
 *
 * Emission failure must never break the worker: the telemetry emit runs
 * in `suspendRunCatching` and failures degrade to a local warning.
 */
internal object WorkerOperationTelemetry {
    suspend fun emit(
        emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        logger: LoggingPort,
        tag: String,
        outcome: OperationOutcome,
        terminalThrowable: Throwable? = null,
    ) {
        if (terminalThrowable != null) {
            // Live-device verification of otelProxy traffic (200 vs the
            // historical all-401 pattern; Sean to confirm with automatic
            // error tracking ON + signed-in + entitled) is a manual device
            // step tracked on ENC-834 — code-side emission is proven by
            // worker tests only.
            try {
                logger.recordExceptionalFailure(
                    tag,
                    outcome.errorMessage ?: outcome.operationName,
                    terminalThrowable,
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

    /**
     * Emits one EXPECTED failure outcome for non-worker sync layers
     * (ENC-1183): orchestrator/trigger/listener branches that skip or
     * fail before a worker runs. Goes through [emit], so emission
     * failure degrades to a local warning and `CancellationException`
     * still propagates (and therefore emits nothing).
     */
    suspend fun emitExpectedFailure(
        emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        logger: LoggingPort,
        tag: String,
        operationName: String,
        errorType: OperationErrorType,
        boundedMessage: String,
        nowMs: Long,
    ) {
        emit(
            emitOperationOutcomeUseCase = emitOperationOutcomeUseCase,
            logger = logger,
            tag = tag,
            outcome =
                OperationOutcome(
                    eventId = UUID.randomUUID().toString(),
                    timestampMs = nowMs,
                    operationName = operationName,
                    outcome = OperationOutcomeKind.FAILURE,
                    failureClass = FailureClassification.EXPECTED,
                    errorType = errorType,
                    errorMessage = boundedMessage,
                    isTerminal = false,
                ),
        )
    }

    /**
     * Fallback logging for emission failures: must never throw for
     * non-cancellation reasons, or emission itself would break the
     * worker whose result it merely annotates. Cancellation still
     * propagates.
     */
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

    /**
     * Builds the single [OperationOutcome] for one `doWork()` invocation
     * from its [resultKind] plus the [pendingFailure] recorded at the
     * failure site, then emits it via [emit]:
     * - [WorkerResultKind.SUCCESS] with no recorded failure → SUCCESS.
     * - [WorkerResultKind.SUCCESS] with a recorded failure → EXPECTED failure
     *   (the schedule must continue, but the operation did not succeed;
     *   the WorkManager result is unchanged).
     * - [WorkerResultKind.RETRY] → EXPECTED failure, never an exceptional record.
     * - [WorkerResultKind.FAILURE] → EXCEPTIONAL terminal failure, recorded exactly
     *   once with the real cause where available, else a synthesized
     *   bounded `IllegalStateException`.
     *
     * `CancellationException` never reaches here: it propagates out of the
     * worker body and emits nothing (WorkManager cancellation).
     */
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
                            eventId = UUID.randomUUID().toString(),
                            timestampMs = nowMs,
                            operationName = operationName,
                            outcome = OperationOutcomeKind.SUCCESS,
                            latencyMs = latencyMs,
                            retryAttempt = retryAttempt,
                        )
                    } else {
                        // Success-mapped run with a recorded operation failure:
                        // emit the expected failure, keep the WorkManager result.
                        expectedFailureOutcome(operationName, nowMs, latencyMs, retryAttempt, pendingFailure)
                    }
                WorkerResultKind.RETRY -> {
                    val failure =
                        pendingFailure
                            ?: WorkerFailureContext(OperationErrorType.UNKNOWN, retryFallbackMessage)
                    expectedFailureOutcome(operationName, nowMs, latencyMs, retryAttempt, failure)
                }
                WorkerResultKind.FAILURE -> {
                    val failure =
                        pendingFailure
                            ?: WorkerFailureContext(OperationErrorType.UNKNOWN, failureFallbackMessage)
                    OperationOutcome(
                        eventId = UUID.randomUUID().toString(),
                        timestampMs = nowMs,
                        operationName = operationName,
                        outcome = OperationOutcomeKind.FAILURE,
                        failureClass = FailureClassification.EXCEPTIONAL,
                        errorType = failure.errorType,
                        errorMessage = failure.boundedMessage,
                        latencyMs = latencyMs,
                        retryAttempt = retryAttempt,
                        isTerminal = true,
                    )
                }
            }
        val terminalThrowable =
            if (resultKind == WorkerResultKind.FAILURE) {
                pendingFailure?.throwable
                    ?: IllegalStateException(pendingFailure?.boundedMessage ?: failureFallbackMessage)
            } else {
                null
            }
        emit(
            emitOperationOutcomeUseCase = emitOperationOutcomeUseCase,
            logger = logger,
            tag = tag,
            outcome = outcome,
            terminalThrowable = terminalThrowable,
        )
    }

    private fun expectedFailureOutcome(
        operationName: String,
        nowMs: Long,
        latencyMs: Long,
        retryAttempt: Int,
        failure: WorkerFailureContext,
    ): OperationOutcome =
        OperationOutcome(
            eventId = UUID.randomUUID().toString(),
            timestampMs = nowMs,
            operationName = operationName,
            outcome = OperationOutcomeKind.FAILURE,
            failureClass = FailureClassification.EXPECTED,
            errorType = failure.errorType,
            errorMessage = failure.boundedMessage,
            latencyMs = latencyMs,
            retryAttempt = retryAttempt,
            isTerminal = false,
        )
}
