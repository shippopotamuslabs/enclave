package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.usecase.sync.DownloadStudioMediaFromCloudUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Thin driving adapter (ENC-522): verifies origin UID, delegates to
 * [DownloadStudioMediaFromCloudUseCase], maps outcome to WorkManager.
 */
@HiltWorker
class MediaCloudDownloadWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val downloadStudioMediaFromCloudUseCase: DownloadStudioMediaFromCloudUseCase,
        private val loggingPort: LoggingPort,
        private val userIdProvider: () -> String?,
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "MediaCloudDownloadWorker"
        }

        override suspend fun doWork(): Result {
            val userId =
                verifySyncOriginUid(
                    originUid = inputData.getString(CloudSyncTrigger.KEY_ORIGIN_UID),
                    currentUid = userIdProvider(),
                    loggingPort = loggingPort,
                    tag = TAG,
                ) ?: return Result.failure()

            return when (val outcome = downloadStudioMediaFromCloudUseCase(userId)) {
                DownloadStudioMediaFromCloudUseCase.Outcome.Locked -> {
                    loggingPort.debug(TAG, "Vault locked; deferring media download")
                    Result.retry()
                }
                DownloadStudioMediaFromCloudUseCase.Outcome.NoWork -> Result.success()
                DownloadStudioMediaFromCloudUseCase.Outcome.Aborted -> {
                    loggingPort.warning(TAG, "Aborting media download: auth or vault state changed")
                    Result.failure()
                }
                is DownloadStudioMediaFromCloudUseCase.Outcome.Completed -> outcome.failures.toWorkerResult()
            }
        }
    }
