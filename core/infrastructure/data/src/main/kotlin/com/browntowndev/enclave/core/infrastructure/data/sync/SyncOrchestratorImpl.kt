package com.browntowndev.enclave.core.infrastructure.data.sync

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.repository.SyncOrchestrator
import com.browntowndev.enclave.application.port.repository.SyncProgress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncOrchestratorImpl
    @Inject
    constructor(
        private val workManager: WorkManager,
        private val userIdProvider: () -> String?,
    ) : SyncOrchestrator {
        companion object {
            private const val UNIQUE_WORK_NAME = CloudSyncTrigger.WORK_INITIAL_SYNC
            private const val WORK_TAG = "initial_sync"
        }

        override val syncProgress: Flow<SyncProgress?> =
            workManager
                .getWorkInfosForUniqueWorkFlow(UNIQUE_WORK_NAME)
                .map { workInfos ->
                    val workInfo = workInfos.firstOrNull { it.state == WorkInfo.State.RUNNING } ?: return@map null
                    val progress = workInfo.progress
                    val fraction = progress.getFloat(InitialSyncWorker.KEY_PROGRESS_FRACTION, -1f).takeIf { it >= 0f }
                    val status = progress.getString(InitialSyncWorker.KEY_PROGRESS_STATUS)
                    SyncProgress(fraction, status)
                }

        override fun enqueueInitialSync(uploadLocalFirst: Boolean) {
            val originUid = userIdProvider()?.takeIf { it.isNotBlank() } ?: return
            val workRequest = buildWorkRequest(uploadLocalFirst = uploadLocalFirst, originUid = originUid)
            val policy = if (uploadLocalFirst) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
            workManager.enqueueUniqueWork(UNIQUE_WORK_NAME, policy, workRequest)
        }

        override suspend fun startInitialSync(uploadLocalFirst: Boolean): Result<Unit> {
            val originUid =
                userIdProvider()?.takeIf { it.isNotBlank() }
                    ?: return Result.failure(IllegalStateException("Not signed in"))

            val existingActive =
                if (!uploadLocalFirst) {
                    workManager
                        .getWorkInfosForUniqueWorkFlow(UNIQUE_WORK_NAME)
                        .first()
                        .firstOrNull { !it.state.isFinished }
                } else {
                    null
                }

            val workId =
                if (existingActive != null) {
                    existingActive.id
                } else {
                    val workRequest = buildWorkRequest(uploadLocalFirst = uploadLocalFirst, originUid = originUid)
                    workManager.enqueueUniqueWork(
                        UNIQUE_WORK_NAME,
                        ExistingWorkPolicy.REPLACE,
                        workRequest,
                    )
                    workRequest.id
                }

            val finishedWorkInfo =
                workManager
                    .getWorkInfoByIdFlow(workId)
                    .first { it?.state?.isFinished == true }

            val isSuccess = finishedWorkInfo?.state == WorkInfo.State.SUCCEEDED
            return if (isSuccess) {
                Result.success(Unit)
            } else {
                val failureMessage =
                    finishedWorkInfo?.outputData?.getString(InitialSyncWorker.KEY_PROGRESS_STATUS)
                        ?: "Unknown sync error"
                Result.failure(IllegalStateException(failureMessage))
            }
        }

        private fun buildWorkRequest(
            uploadLocalFirst: Boolean,
            originUid: String,
        ): OneTimeWorkRequest =
            OneTimeWorkRequestBuilder<InitialSyncWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setInputData(
                    workDataOf(
                        InitialSyncWorker.KEY_UPLOAD_LOCAL_FIRST to uploadLocalFirst,
                        CloudSyncTrigger.KEY_ORIGIN_UID to originUid,
                    ),
                ).addTag(WORK_TAG)
                .build()
    }
