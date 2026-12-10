package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.usecase.sync.SyncStudioMediaToCloudUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Thin driving adapter (ENC-522): verifies origin UID, delegates to
 * [SyncStudioMediaToCloudUseCase], triggers metadata sync on clean
 * completion, and maps the outcome to WorkManager.
 */
@HiltWorker
class MediaCloudSyncWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val syncStudioMediaToCloudUseCase: SyncStudioMediaToCloudUseCase,
        private val loggingPort: LoggingPort,
        private val userIdProvider: () -> String?,
        private val syncTrigger: CloudSyncTrigger,
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "MediaCloudSyncWorker"
        }

        override suspend fun doWork(): Result {
            val userId =
                verifySyncOriginUid(
                    originUid = inputData.getString(CloudSyncTrigger.KEY_ORIGIN_UID),
                    currentUid = userIdProvider(),
                    loggingPort = loggingPort,
                    tag = TAG,
                ) ?: return Result.failure()

            return when (val outcome = syncStudioMediaToCloudUseCase(userId)) {
                SyncStudioMediaToCloudUseCase.Outcome.Locked -> {
                    loggingPort.debug(TAG, "Vault locked; deferring media sync")
                    Result.retry()
                }
                SyncStudioMediaToCloudUseCase.Outcome.NoWork -> Result.success()
                SyncStudioMediaToCloudUseCase.Outcome.Aborted -> {
                    loggingPort.warning(TAG, "Aborting media sync: auth or vault state changed")
                    Result.failure()
                }
                is SyncStudioMediaToCloudUseCase.Outcome.Completed -> {
                    if (outcome.failures.isEmpty()) {
                        syncTrigger.triggerMetadata()
                    }
                    outcome.failures.toWorkerResult()
                }
            }
        }
    }
