package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CancellationException

/**
 * Failure context captured at a download-worker failure site and consumed
 * once by the worker-boundary emission wrapper (ENC-834). [throwable] is
 * the real failure cause where the site has one; null where the use-case
 * outcome collapses failure to a message string (the wrapper synthesizes
 * a bounded `IllegalStateException` for terminal recording only).
 */
internal data class DownloadFailureContext(
    val errorType: OperationErrorType,
    val boundedMessage: String,
    val throwable: Throwable? = null,
)

/**
 * Centralized operation-outcome emission for the download workers
 * (ENC-834). Called exactly once per `doWork()` invocation by the worker
 * wrapper — never per file, never per retry. Terminal (exceptional)
 * failures additionally record through [LoggingPort.recordExceptionalFailure]
 * exactly once; retryable (expected) failures never record there.
 *
 * Emission failure must never break the download: the telemetry emit runs
 * in `suspendRunCatching` and failures degrade to a local warning.
 */
internal object DownloadWorkerTelemetry {
    suspend fun emit(
        telemetryEventPort: TelemetryEventPort,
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
                logger.warning(tag, "Failed to record exceptional download failure: ${t::class.simpleName}")
            }
        }
        suspendRunCatching {
            telemetryEventPort.emitOperationOutcome(outcome)
        }.exceptionOrNull()?.let { failure ->
            logger.warning(tag, "Failed to emit download operation outcome: ${failure::class.simpleName}")
        }
    }
}
