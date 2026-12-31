package com.browntowndev.enclave.core.infrastructure.data.sync

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.repository.SyncOrchestratorPort
import com.browntowndev.enclave.application.port.repository.SyncProgress
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncOrchestratorImpl
    @Inject
    constructor(
        private val workManager: WorkManager,
        private val userIdProvider: () -> String?,
        private val emitter: SyncExpectedFailureEmitter,
        private val syncTrigger: CloudSyncTrigger,
    ) : SyncOrchestratorPort {
        companion object {
            private const val TAG = "SyncOrchestratorImpl"
            const val OPERATION_INITIAL_RESULT = "cloud.sync.initial.result"
            private const val UNIQUE_WORK_NAME = CloudSyncTrigger.WORK_INITIAL_SYNC
            private const val WORK_TAG = "initial_sync"

            // WorkInfo exposes no inputData, so origin/upload routing rides on tags
            // (the same values also stored in inputData for the worker itself).
            private const val TAG_ORIGIN_UID_PREFIX = "initial_sync_uid:"
            private const val TAG_UPLOAD_LOCAL_FIRST_PREFIX = "initial_sync_upload:"
        }

        // Serializes find-or-enqueue so two concurrent callers cannot both miss the
        // matching active work and REPLACE-enqueue over each other (ENC-1347).
        private val findOrEnqueueMutex = Mutex()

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

        override suspend fun enqueueInitialSync(uploadLocalFirst: Boolean) {
            val originUid = userIdProvider()?.takeIf { it.isNotBlank() }
            if (originUid == null) {
                DebugLog.w(
                    TAG,
                    "Skipping enqueueInitialSync(uploadLocalFirst=$uploadLocalFirst): signed-out or blank user ID",
                )
                emitExpectedFailure(OPERATION_SYNC_ENQUEUE, OperationErrorType.AUTH_UNAUTHENTICATED, "no_signed_in_user")
                return
            }
            findOrEnqueueInitialSyncWorkId(originUid, uploadLocalFirst)
        }

        override suspend fun awaitInitialSync(uploadLocalFirst: Boolean): Result<Unit> {
            val originUid = userIdProvider()?.takeIf { it.isNotBlank() }
            if (originUid == null) {
                emitExpectedFailure(OPERATION_SYNC_ENQUEUE, OperationErrorType.AUTH_UNAUTHENTICATED, "no_signed_in_user")
                return Result.failure(IllegalStateException("Not signed in"))
            }

            val workId = findOrEnqueueInitialSyncWorkId(originUid, uploadLocalFirst)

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
                val isCancelled = finishedWorkInfo?.state == WorkInfo.State.CANCELLED
                val token =
                    if (isCancelled) {
                        "initial_sync_work_cancelled"
                    } else {
                        "initial_sync_work_failed"
                    }
                val errorType =
                    if (isCancelled) {
                        OperationErrorType.CANCELED_BY_POLICY
                    } else {
                        OperationErrorType.TRANSIENT_RETRY
                    }
                emitExpectedFailure(OPERATION_INITIAL_RESULT, errorType, token)
                Result.failure(IllegalStateException(failureMessage))
            }
        }

        override fun cancelSyncWork() {
            syncTrigger.cancelAllSyncWork()
        }

        private suspend fun emitExpectedFailure(
            operationName: String,
            errorType: OperationErrorType,
            boundedMessage: String,
        ) {
            emitter.emitExpectedFailure(
                tag = TAG,
                operationName = operationName,
                errorType = errorType,
                boundedMessage = boundedMessage,
            )
        }

        /**
         * Returns the id of matching active (unfinished, same uid + upload flag) work when one
         * exists. Otherwise builds and REPLACE-enqueues fresh work and returns its id. Finished
         * work never matches, so callers after completion enqueue fresh work.
         */
        private suspend fun findOrEnqueueInitialSyncWorkId(
            originUid: String,
            uploadLocalFirst: Boolean,
        ): UUID = findOrEnqueueMutex.withLock {
            val matchingActive = findMatchingActiveWork(originUid, uploadLocalFirst)
            if (matchingActive != null) {
                DebugLog.d(
                    TAG,
                    "Skipping enqueueInitialSync: matching active work id=${matchingActive.id} state=${matchingActive.state}",
                )
                matchingActive.id
            } else {
                val workRequest = buildWorkRequest(uploadLocalFirst = uploadLocalFirst, originUid = originUid)
                DebugLog.i(
                    TAG,
                    "Enqueuing initial sync work id=${workRequest.id} uploadLocalFirst=$uploadLocalFirst policy=REPLACE",
                )
                workManager.enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, workRequest)
                workRequest.id
            }
        }

        private suspend fun findMatchingActiveWork(
            originUid: String,
            uploadLocalFirst: Boolean,
        ): WorkInfo? {
            val expectedUidTag = "$TAG_ORIGIN_UID_PREFIX$originUid"
            val expectedUploadTag = "$TAG_UPLOAD_LOCAL_FIRST_PREFIX$uploadLocalFirst"
            return workManager
                .getWorkInfosForUniqueWorkFlow(UNIQUE_WORK_NAME)
                .first()
                .firstOrNull { workInfo ->
                    !workInfo.state.isFinished &&
                        expectedUidTag in workInfo.tags &&
                        expectedUploadTag in workInfo.tags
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
                .addTag("$TAG_ORIGIN_UID_PREFIX$originUid")
                .addTag("$TAG_UPLOAD_LOCAL_FIRST_PREFIX$uploadLocalFirst")
                .build()
    }
