package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.usecase.sync.CloudPurgeType
import com.browntowndev.enclave.application.usecase.sync.PurgeCloudDataUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Thin driving adapter (ENC-262): translates the purge-type input into
 * a [CloudPurgeType], calls [PurgeCloudDataUseCase] once, and maps the
 * outcome to a WorkManager result.
 */
@HiltWorker
class CloudPurgeWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val purgeCloudDataUseCase: PurgeCloudDataUseCase,
        private val loggingPort: LoggingPort,
        private val userIdProvider: () -> String?,
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "CloudPurgeWorker"
            const val KEY_PURGE_TYPE = "purge_type"
            const val KEY_PURGE_CUTOFF_MILLIS = "purge_cutoff_millis"

            const val TYPE_CHATS = "CHATS"
            const val TYPE_MEDIA = "MEDIA"
            const val TYPE_MEMORIES = "MEMORIES"
            const val TYPE_ARTIFACTS = "ARTIFACTS"
        }

        override suspend fun doWork(): Result {
            verifySyncOriginUid(
                originUid = inputData.getString(CloudSyncTrigger.KEY_ORIGIN_UID),
                currentUid = userIdProvider(),
                loggingPort = loggingPort,
                tag = TAG,
            ) ?: return Result.failure()

            val purgeType =
                when (inputData.getString(KEY_PURGE_TYPE)) {
                    TYPE_CHATS -> CloudPurgeType.CHATS
                    TYPE_MEDIA -> CloudPurgeType.MEDIA
                    TYPE_MEMORIES -> CloudPurgeType.MEMORIES
                    TYPE_ARTIFACTS -> CloudPurgeType.ARTIFACTS
                    else -> {
                        loggingPort.error(TAG, "Unknown purge type: ${inputData.getString(KEY_PURGE_TYPE)}")
                        return Result.failure()
                    }
                }
            // Fail closed (ENC-632): a purge without its confirmation-time
            // cutoff must never fall back to unbounded deletion. Work queued
            // by an older app version has no cutoff; the user can re-run the
            // delete-all action under the new build.
            val cutoffMillis = inputData.getLong(KEY_PURGE_CUTOFF_MILLIS, 0L)
            if (cutoffMillis <= 0L) {
                loggingPort.error(TAG, "Cloud purge missing cutoff for type: $purgeType; refusing unbounded purge")
                return Result.failure()
            }
            loggingPort.debug(TAG, "Starting cloud purge for type: $purgeType with cutoff=$cutoffMillis")

            return when (val outcome = purgeCloudDataUseCase(purgeType, cutoffMillis)) {
                PurgeCloudDataUseCase.Outcome.Success -> {
                    loggingPort.debug(TAG, "Cloud purge successful for type: $purgeType")
                    Result.success()
                }
                is PurgeCloudDataUseCase.Outcome.Failed -> {
                    loggingPort.warning(TAG, "Cloud purge failed for type: $purgeType, error: ${outcome.cause?.message}")
                    Result.retry()
                }
            }
        }
    }
