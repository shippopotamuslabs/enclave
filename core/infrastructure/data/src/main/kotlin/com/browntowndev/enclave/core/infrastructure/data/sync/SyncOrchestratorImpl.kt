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
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerOperationTelemetry
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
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
        private val loggingPort: LoggingPort,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
    ) : SyncOrchestratorPort {
        companion object {
            private const val TAG = "SyncOrchestratorImpl"
            const val OPERATION_ENQUEUE = "cloud.sync.enqueue"
            const val OPERATION_INITIAL_RESULT = "cloud.sync.initial.result"
            private const val UNIQUE_WORK_NAME = CloudSyncTrigger.WORK_INITIAL_SYNC
            private const val WORK_TAG = "initial_sync"

            // WorkInfo exposes no inputData, so origin/upload routing rides on tags
            // (the same values also stored in inputData for the worker itself).
            private const val TAG_ORIGIN_UID_PREFIX = "initial_sync_uid:"
            private const val TAG_UPLOAD_LOCAL_FIRST_PREFIX = "initial_sync_upload:"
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

        override suspend fun enqueueInitialSync(uploadLocalFirst: Boolean) {
            val originUid = userIdProvider()?.takeIf { it.isNotBlank() }
            if (originUid == null) {
                loggingPort.warning(
                    TAG,
                    "Skipping enqueueInitialSync(uploadLocalFirst=$uploadLocalFirst): signed-out or blank user ID",
                )
                emitExpectedFailure(OPERATION_ENQUEUE, OperationErrorType.AUTH_UNAUTHENTICATED, "no_signed_in_user")
                return
            }
            val matchingActive = findMatchingActiveWork(originUid, uploadLocalFirst)
            if (matchingActive != null) {
                loggingPort.debug(
                    TAG,
                    "Skipping enqueueInitialSync: matching active work id=${matchingActive.id} state=${matchingActive.state}",
                )
                return
            }
            val workRequest = buildWorkRequest(uploadLocalFirst = uploadLocalFirst, originUid = originUid)
            loggingPort.info(
                TAG,
                "Enqueuing initial sync work id=${workRequest.id} uploadLocalFirst=$uploadLocalFirst policy=REPLACE",
            )
            workManager.enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, workRequest)
        }

        override suspend fun startInitialSync(uploadLocalFirst: Boolean): Result<Unit> {
            val originUid = userIdProvider()?.takeIf { it.isNotBlank() }
            if (originUid == null) {
                emitExpectedFailure(OPERATION_ENQUEUE, OperationErrorType.AUTH_UNAUTHENTICATED, "no_signed_in_user")
                return Result.failure(IllegalStateException("Not signed in"))
            }

            val matchingActive = findMatchingActiveWork(originUid, uploadLocalFirst)
            val workId =
                if (matchingActive != null) {
                    matchingActive.id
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
                val token =
                    if (finishedWorkInfo?.state == WorkInfo.State.CANCELLED) {
                        "initial_sync_work_cancelled"
                    } else {
                        "initial_sync_work_failed"
                    }
                emitExpectedFailure(OPERATION_INITIAL_RESULT, OperationErrorType.UNKNOWN, token)
                Result.failure(IllegalStateException(failureMessage))
            }
        }

        private suspend fun emitExpectedFailure(
            operationName: String,
            errorType: OperationErrorType,
            boundedMessage: String,
        ) {
            WorkerOperationTelemetry.emitExpectedFailure(
                emitOperationOutcomeUseCase = emitOperationOutcomeUseCase,
                logger = loggingPort,
                tag = TAG,
                operationName = operationName,
                errorType = errorType,
                boundedMessage = boundedMessage,
                nowMs = clock.currentTimeMillis(),
            )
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
