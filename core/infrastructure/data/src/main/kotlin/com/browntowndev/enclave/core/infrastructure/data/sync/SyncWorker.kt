package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.usecase.sync.SyncPendingChangesUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Thin driving adapter (ENC-262): verifies the origin UID from its
 * input, calls [SyncPendingChangesUseCase] once, and maps the outcome
 * to a WorkManager result. Permission-denied classification stays here
 * because it inspects Firebase exception types owned by this module.
 */
@HiltWorker
class SyncWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val syncPendingChangesUseCase: SyncPendingChangesUseCase,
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

            return when (val outcome = syncPendingChangesUseCase()) {
                SyncPendingChangesUseCase.Outcome.Success -> {
                    loggingPort.debug(TAG, "Sync completed successfully")
                    Result.success()
                }
                is SyncPendingChangesUseCase.Outcome.Failed -> {
                    loggingPort.warning(TAG, "Sync failed: ${outcome.cause?.message}")
                    if (outcome.cause.isPermissionDenied()) Result.failure() else Result.retry()
                }
            }
        }
    }
