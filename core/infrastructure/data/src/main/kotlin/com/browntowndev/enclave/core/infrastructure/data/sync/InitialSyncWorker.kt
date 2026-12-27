package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationEnqueuePort
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncListeningUseCase
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncResult
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryCoroutineWorker
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import java.io.IOException

@HiltWorker
class InitialSyncWorker
    // ENC-943 (LongParameterList, 9 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val startCloudSyncListeningUseCase: StartCloudSyncListeningUseCase,
        private val loggingPort: LoggingPort,
        private val cloudSyncTrigger: CloudSyncTrigger,
        private val userIdProvider: () -> String?,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
        private val embeddingRegenerationEnqueuePort: EmbeddingRegenerationEnqueuePort,
    ) : TelemetryCoroutineWorker(context, params, emitOperationOutcomeUseCase, loggingPort, clock) {
        override val telemetryOperationName: String = OPERATION_NAME
        override val telemetryTag: String = TAG
        override val telemetryRetryFallbackMessage: String = "initial_sync_retry"
        override val telemetryFailureFallbackMessage: String = "initial_sync_failed"

        companion object {
            private const val TAG = "InitialSyncWorker"
            const val OPERATION_NAME = "cloud.sync.initial"
            const val KEY_UPLOAD_LOCAL_FIRST = "upload_local_first"
            const val KEY_PROGRESS_FRACTION = "progress_fraction"
            const val KEY_PROGRESS_STATUS = "progress_status"
            const val KEY_APPLIED_COUNT = "applied_count"
            const val KEY_TOTAL_ESTIMATE = "total_estimate"
            private const val MAX_RETRY_ATTEMPTS = 3
        }

        override suspend fun getForegroundInfo(): ForegroundInfo {
            SyncForegroundNotificationHelper.ensureChannel(applicationContext)
            return SyncForegroundNotificationHelper.buildForegroundInfo(
                context = applicationContext,
                notificationId = SyncForegroundNotificationHelper.INITIAL_SYNC_NOTIFICATION_ID,
                title = "Syncing Enclave account",
                text = "Restoring cloud data...",
            )
        }

        override suspend fun runWork(recorder: WorkerFailureRecorder): WorkerRunResult {
            val originUid =
                verifySyncOriginUid(
                    originUid = inputData.getString(CloudSyncTrigger.KEY_ORIGIN_UID),
                    currentUid = userIdProvider(),
                    loggingPort = loggingPort,
                    tag = TAG,
                )
            if (originUid == null) {
                recorder.recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, ORIGIN_UID_MISMATCH_REASON)
                return WorkerRunResult.failure(workDataOf(KEY_PROGRESS_STATUS to ORIGIN_UID_MISMATCH_REASON))
            }

            SyncForegroundNotificationHelper.ensureChannel(applicationContext)
            trySetSyncForeground(getForegroundInfo(), loggingPort, TAG)

            return try {
                val uploadLocalFirst = inputData.getBoolean(KEY_UPLOAD_LOCAL_FIRST, true)
                loggingPort.debug(TAG, "Starting initial sync worker, uploadLocalFirst=$uploadLocalFirst")

                when (val syncResult = runCloudSync(uploadLocalFirst)) {
                    is StartCloudSyncResult.Started -> {
                        loggingPort.info(TAG, "Initial sync completed successfully")
                        cloudSyncTrigger.triggerMediaDownload()
                        runGuardedResume()
                        WorkerRunResult.success()
                    }
                    is StartCloudSyncResult.SubscriptionRequired -> {
                        loggingPort.info(TAG, "Initial sync skipped: subscription required")
                        recorder.recordFailure(OperationErrorType.AUTH_NOT_ENTITLED, "subscription_required")
                        WorkerRunResult.success()
                    }
                    is StartCloudSyncResult.Failed -> {
                        val error = syncResult.cause
                        loggingPort.error(TAG, "Initial sync failed", error)
                        val errorType = error.syncOperationErrorType()
                        recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, error))
                        if (error.isRetryableIoError() && runAttemptCount < MAX_RETRY_ATTEMPTS) {
                            WorkerRunResult.retry()
                        } else {
                            WorkerRunResult.failure(
                                workDataOf(KEY_PROGRESS_STATUS to (error.message ?: "Unknown sync error")),
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                loggingPort.info(TAG, "Initial sync worker cancelled")
                throw e
            } catch (e: IOException) {
                handleExceptionResult(e, retryable = runAttemptCount < MAX_RETRY_ATTEMPTS, recorder = recorder)
            } catch (e: Exception) {
                val retryable = e.cause is IOException && runAttemptCount < MAX_RETRY_ATTEMPTS
                handleExceptionResult(e, retryable = retryable, recorder = recorder)
            }
        }

        private suspend fun runGuardedResume() {
            try {
                embeddingRegenerationEnqueuePort.resumePendingIfNeeded()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggingPort.warning(TAG, "Post-sync indexing resume failed: ${e.message}")
            }
        }

        private suspend fun runCloudSync(uploadLocalFirst: Boolean): StartCloudSyncResult =
            startCloudSyncListeningUseCase(
                uploadLocalFirst = uploadLocalFirst,
                onProgress = { progress ->
                    setProgress(
                        workDataOf(
                            KEY_PROGRESS_FRACTION to (progress.progressFraction ?: -1f),
                            KEY_PROGRESS_STATUS to progress.status,
                            KEY_APPLIED_COUNT to progress.appliedCount,
                            KEY_TOTAL_ESTIMATE to (progress.totalEstimate ?: -1L),
                        ),
                    )
                    trySetSyncForeground(
                        SyncForegroundNotificationHelper.buildForegroundInfo(
                            context = applicationContext,
                            notificationId = SyncForegroundNotificationHelper.INITIAL_SYNC_NOTIFICATION_ID,
                            title = "Syncing Enclave account",
                            text = progress.status,
                            progressFraction = progress.progressFraction,
                        ),
                        loggingPort,
                        TAG,
                    )
                },
            )

        private fun handleExceptionResult(
            error: Exception,
            retryable: Boolean,
            recorder: WorkerFailureRecorder,
        ): WorkerRunResult {
            loggingPort.error(TAG, "Initial sync worker threw exception", error)
            val errorType = error.syncOperationErrorType()
            recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, error))
            return if (retryable) {
                WorkerRunResult.retry()
            } else {
                WorkerRunResult.failure(
                    workDataOf(KEY_PROGRESS_STATUS to (error.message ?: "Sync process threw exception")),
                )
            }
        }

        private fun Throwable.isRetryableIoError(): Boolean = this is IOException || cause is IOException
    }
