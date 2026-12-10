package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.usecase.sync.SyncMessageFilesToCloudUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Thin driving adapter (ENC-522): verifies origin UID, delegates to
 * [SyncMessageFilesToCloudUseCase], triggers metadata sync on clean
 * completion, and maps the outcome to WorkManager.
 */
@HiltWorker
class MessageFileCloudSyncWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val syncMessageFilesToCloudUseCase: SyncMessageFilesToCloudUseCase,
        private val loggingPort: LoggingPort,
        private val userIdProvider: () -> String?,
        private val syncTrigger: CloudSyncTrigger,
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "MessageFileSyncWorker"
        }

        override suspend fun doWork(): Result {
            val userId =
                verifySyncOriginUid(
                    originUid = inputData.getString(CloudSyncTrigger.KEY_ORIGIN_UID),
                    currentUid = userIdProvider(),
                    loggingPort = loggingPort,
                    tag = TAG,
                ) ?: return Result.failure()

            return when (val outcome = syncMessageFilesToCloudUseCase(userId)) {
                SyncMessageFilesToCloudUseCase.Outcome.Locked -> {
                    loggingPort.debug(TAG, "Vault locked; deferring file sync")
                    Result.retry()
                }
                SyncMessageFilesToCloudUseCase.Outcome.NoWork -> Result.success()
                SyncMessageFilesToCloudUseCase.Outcome.Aborted -> {
                    loggingPort.warning(TAG, "Aborting file sync: auth or vault state changed")
                    Result.failure()
                }
                is SyncMessageFilesToCloudUseCase.Outcome.Completed -> {
                    if (outcome.failures.isEmpty()) {
                        syncTrigger.triggerMetadata()
                    }
                    outcome.failures.toWorkerResult()
                }
            }
        }
    }
