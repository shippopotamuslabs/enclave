package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.usecase.sync.SyncMessageFilesToCloudUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryCoroutineWorker
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Thin driving adapter (ENC-522): verifies origin UID, delegates to
 * [SyncMessageFilesToCloudUseCase], triggers metadata sync on clean
 * completion, and maps the outcome to WorkManager.
 * Operation-outcome emission (ENC-842) follows the ENC-834 wrapper
 * pattern: exactly one outcome per invocation.
 */
@HiltWorker
class MessageFileCloudSyncWorker
    // ENC-1433: Hilt @AssistedInject worker; Context and WorkerParameters are assisted and each use case is a separately injected binding.
    @Suppress("LongParameterList")
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val syncMessageFilesToCloudUseCase: SyncMessageFilesToCloudUseCase,
        private val userIdProvider: () -> String?,
        private val syncTrigger: CloudSyncTrigger,
        private val telemetry: Telemetry,
        private val clock: Clock,
    ) : TelemetryCoroutineWorker(context, params, telemetry, clock) {
        override val telemetryOperationName: String = OPERATION_NAME
        override val telemetryTag: String = TAG

        override val telemetryRetryFallbackMessage: String = "messagefile_sync_retry"

        override val telemetryFailureFallbackMessage: String = "messagefile_sync_failed"

        companion object {
            private const val TAG = "MessageFileSyncWorker"
            const val OPERATION_NAME = "messagefile.cloud.sync"
        }

        override suspend fun runWork(recorder: WorkerFailureRecorder): WorkerRunResult {
            val userId =
                verifySyncOriginUid(
                    originUid = inputData.getString(CloudSyncTrigger.KEY_ORIGIN_UID),
                    currentUid = userIdProvider(),
                    tag = TAG,
                )
            if (userId == null) {
                recorder.recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "origin_uid_mismatch")
                return WorkerRunResult.failure()
            }

            return when (val outcome = syncMessageFilesToCloudUseCase(userId)) {
                SyncMessageFilesToCloudUseCase.Outcome.Locked -> {
                    DebugLog.d(TAG, "Vault locked; deferring file sync")
                    recorder.recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "vault_locked")
                    WorkerRunResult.retry()
                }
                SyncMessageFilesToCloudUseCase.Outcome.NoWork -> WorkerRunResult.success()
                SyncMessageFilesToCloudUseCase.Outcome.Aborted -> {
                    DebugLog.w(TAG, "Aborting file sync: auth or vault state changed")
                    recorder.recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "session_aborted")
                    WorkerRunResult.failure()
                }
                is SyncMessageFilesToCloudUseCase.Outcome.Completed -> {
                    if (outcome.failures.isEmpty()) {
                        syncTrigger.triggerMetadata()
                    } else {
                        outcome.failures.primaryFailureContext()?.let { recorder.recordFailure(it) }
                    }
                    outcome.failures.toWorkerResult()
                }
            }
        }
    }
