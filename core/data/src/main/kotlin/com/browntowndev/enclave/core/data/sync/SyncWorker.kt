package com.browntowndev.enclave.core.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.domain.port.inference.LoggingPort
import com.browntowndev.enclave.domain.port.repository.CloudSyncPort
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class SyncWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val cloudSyncPort: CloudSyncPort,
        private val loggingPort: LoggingPort,
        private val userIdProvider: () -> String?,
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "SyncWorker"
        }

        override suspend fun doWork(): Result {
            verifySyncOriginUid(
                originUid = inputData.getString(CloudSyncTrigger.KEY_ORIGIN_UID),
                currentUid = userIdProvider(),
                loggingPort = loggingPort,
                tag = TAG,
            ) ?: return Result.failure()

            return try {
                val result = cloudSyncPort.syncPendingChanges()
                if (result.isSuccess) {
                    loggingPort.debug(TAG, "Sync completed successfully")
                    Result.success()
                } else {
                    val cause = result.exceptionOrNull()
                    loggingPort.warning(TAG, "Sync failed: ${cause?.message}")
                    if (cause.isPermissionDenied()) Result.failure() else Result.retry()
                }
            } catch (e: Exception) {
                loggingPort.error(TAG, "Sync threw exception", e)
                if (e.isPermissionDenied()) Result.failure() else Result.retry()
            }
        }
    }
