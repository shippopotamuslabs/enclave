package com.browntowndev.enclave.core.infrastructure.data.cac

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryCoroutineWorker
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.infrastructure.data.telemetry.genericOperationErrorType
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.cac.CacPendingStopOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/**
 * Retries one tombstoned CAC session stop (ENC-388). Strictly scoped to
 * already-deleted/tombstoned chat cleanup retries (ENC-1492): live user
 * and agent stops go directly through `CacSessionLifecyclePort.stop` /
 * `completeAndStop`. On the daemon side `session.stop` routes through
 * `checkpointStopSession` (CAC-117). Clears the binding on success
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
        private val telemetry: Telemetry,
        private val clock: Clock,
    ) : TelemetryCoroutineWorker(context, params, telemetry, clock) {
        override val telemetryOperationName: String = OPERATION_NAME
        override val telemetryTag: String = TAG

        override val telemetryRetryFallbackMessage: String = "cac_stop_retry"

        override val telemetryFailureFallbackMessage: String = "cac_stop_failed"

        companion object {
            const val TAG = "CacSessionStopWorker"
            const val OPERATION_NAME = "cac.session.stop"
            const val KEY_CHAT_ID = "cac_chat_id"
        }

        override suspend fun runWork(recorder: WorkerFailureRecorder): WorkerRunResult {
            val chatId = inputData.getString(KEY_CHAT_ID)
            if (chatId == null) {
                recorder.recordFailure(OperationErrorType.VALIDATION_FAILED, "missing_chat_id")
                return WorkerRunResult.failure()
            }
            // processPendingStop can throw outside its own handling
            // (binding-store/settings failures): guard it so the throw
            // still emits exactly one outcome and retries with the
            // tombstone intact instead of escaping doWork (ENC-842).
            val outcome =
                try {
                    val pendingStopOutcome = lifecycle.processPendingStop(chatId)
                    DebugLog.d(TAG, "Deferred CAC stop for chat $chatId finished with outcome $pendingStopOutcome")
                    pendingStopOutcome
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val errorType = e.genericOperationErrorType()
                    recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, e))
                    return WorkerRunResult.retry()
                }
            return when (outcome) {
                CacPendingStopOutcome.Cleared -> WorkerRunResult.success()
                CacPendingStopOutcome.Retry -> {
                    recorder.recordFailure(OperationErrorType.NETWORK_OFFLINE, "stop_retry")
                    WorkerRunResult.retry()
                }
                CacPendingStopOutcome.Mismatch -> {
                    recorder.recordFailure(OperationErrorType.VALIDATION_FAILED, "daemon_mismatch")
                    WorkerRunResult.failure()
                }
            }
        }
    }
