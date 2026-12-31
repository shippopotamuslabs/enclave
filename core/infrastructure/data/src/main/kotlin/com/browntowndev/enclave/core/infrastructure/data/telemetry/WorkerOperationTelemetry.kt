package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.application.port.content.BlobIntegrityException
import com.browntowndev.enclave.application.port.content.UserContentException
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.util.suspendRunCatching
import java.util.UUID
import kotlinx.coroutines.CancellationException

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
 * the worker-boundary emission wrapper (ENC-834, generalized ENC-842,
 * ENC-1288). [throwable] is the real failure cause where the site has one,
 * or null where the outcome collapses failure to a bounded token; terminal
 * failures log locally via `DebugLog.e` without synthesizing a
 * throwable. [boundedMessage] carries only error-type codes/tokens/counts —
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
 * Centralized operation-outcome emission for `:core:infrastructure:data`.
 * Worker entry point ([emitForResult]): called exactly once per `doWork()`
 * invocation by the worker wrapper — never per item, never per retry.
 * Terminal (exceptional) failures emit [OperationOutcome] with
 * [OperationErrorType.UNEXPECTED_FAILURE] (or [OperationErrorType.UNKNOWN]
 * fallback), driving `enclave.operation.outcomes{enclave.failure.class="exceptional"}`
 * without calling `CrashBoundary` from `:core:infrastructure:data` (ENC-1288).
 */
internal object WorkerOperationTelemetry {
    suspend fun emit(
        telemetry: Telemetry,
        tag: String,
        outcome: OperationOutcome,
    ) {
        suspendRunCatching {
            telemetry.emit(outcome)
        }.exceptionOrNull()?.let { failure ->
            warnSafely(tag, "Failed to emit operation outcome: ${failure::class.simpleName}")
        }
    }

    private fun warnSafely(
        tag: String,
        message: String,
    ) {
        try {
            DebugLog.w(tag, message)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Secondary logging failure: emission already failed; swallow.
        }
    }

    private fun logTerminalFailureSafely(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        try {
            DebugLog.e(tag, message, throwable)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            warnSafely(tag, "Failed to log terminal failure: ${t::class.simpleName}")
        }
    }

    // ENC-943 (LongParameterList, 11 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    suspend fun emitForResult(
        telemetry: Telemetry,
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
                    logTerminalFailureSafely(tag, failure.boundedMessage, failure.throwable)
                    exceptionalFailureOutcome(operationName, nowMs, latencyMs, retryAttempt, failure)
                }
            }
        emit(
            telemetry = telemetry,
            tag = tag,
            outcome = outcome,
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
        val expectedErrorType = failure.errorType.expectedOrTransientRetry()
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
        // Typed chunked-blob failures (integrity mismatch, user-content
        // entitlement denial) keep their bounded error type in the terminal
        // outcome; their terminal classification is decided by the sync
        // helpers (SyncPermissionDenied). Everything else collapses to
        // UNEXPECTED_FAILURE as before.
        val carriesTypedContentFailure =
            failure.throwable.causeChain().any { it is BlobIntegrityException || it is UserContentException }
        val exceptionalErrorType =
            if (failure.errorType.failureClass == FailureClassification.EXCEPTIONAL || carriesTypedContentFailure) {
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
