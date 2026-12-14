package com.browntowndev.enclave.core.infrastructure.data.cac

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerOperationTelemetry
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.cac.CacPendingStopOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Retries one tombstoned CAC session stop (ENC-388): the chat is already
 * deleted, so this is purely daemon cleanup. Clears the binding on success
 * and on SessionGone, retries with backoff while the daemon is unreachable,
 * and fails (leaving the tombstone) when the configured daemon no longer
 * matches the binding, so it never stops sessions on the wrong daemon.
 * Operation-outcome emission (ENC-842) follows the ENC-834 wrapper
 * pattern: exactly one outcome per invocation.
 */
@HiltWorker
class CacSessionStopWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val lifecycle: CacSessionLifecyclePort,
        private val loggingPort: LoggingPort,
        private val telemetryEventPort: TelemetryEventPort,
        private val clock: Clock,
    ) : CoroutineWorker(context, params) {
        companion object {
            const val TAG = "CacSessionStopWorker"
            const val OPERATION_NAME = "cac.session.stop"
            const val KEY_CHAT_ID = "cac_chat_id"
        }

        private var pendingFailure: WorkerFailureContext? = null

        override suspend fun doWork(): Result {
            pendingFailure = null
            val startedMs = clock.currentTimeMillis()
            val result = runWork()
            emitOutcomeFor(result, startedMs)
            return result
        }

        private suspend fun runWork(): Result {
            val chatId = inputData.getString(KEY_CHAT_ID)
            if (chatId == null) {
                recordFailure(OperationErrorType.VALIDATION_FAILED, "missing_chat_id")
                return Result.failure()
            }
            val outcome = lifecycle.processPendingStop(chatId)
            loggingPort.debug(TAG, "Deferred CAC stop for chat $chatId finished with outcome $outcome")
            return when (outcome) {
                CacPendingStopOutcome.Cleared -> Result.success()
                CacPendingStopOutcome.Retry -> {
                    recordFailure(OperationErrorType.NETWORK_OFFLINE, "stop_retry")
                    Result.retry()
                }
                CacPendingStopOutcome.Mismatch -> {
                    recordFailure(OperationErrorType.VALIDATION_FAILED, "daemon_mismatch")
                    Result.failure()
                }
            }
        }

        private fun recordFailure(
            errorType: OperationErrorType,
            boundedMessage: String,
            throwable: Throwable? = null,
        ) {
            pendingFailure = WorkerFailureContext(errorType, boundedMessage, throwable)
        }

        private suspend fun emitOutcomeFor(
            result: Result,
            startedMs: Long,
        ) {
            WorkerOperationTelemetry.emitForResult(
                telemetryEventPort = telemetryEventPort,
                logger = loggingPort,
                tag = TAG,
                operationName = OPERATION_NAME,
                result = result,
                startedMs = startedMs,
                nowMs = clock.currentTimeMillis(),
                retryAttempt = runAttemptCount,
                pendingFailure = pendingFailure,
                retryFallbackMessage = "cac_stop_retry",
                failureFallbackMessage = "cac_stop_failed",
            )
        }
    }
