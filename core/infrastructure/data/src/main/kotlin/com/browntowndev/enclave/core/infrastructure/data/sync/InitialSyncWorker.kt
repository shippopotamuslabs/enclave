package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryCoroutineWorker
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncListeningUseCase
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncResult
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import java.io.IOException

@HiltWorker
class InitialSyncWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val startCloudSyncListeningUseCase: StartCloudSyncListeningUseCase,
        private val loggingPort: LoggingPort,
        private val cloudSyncTrigger: CloudSyncTrigger,
        private val userIdProvider: () -> String?,
        private val telemetryEventPort: TelemetryEventPort,
        private val clock: Clock,
    ) : TelemetryCoroutineWorker(context, params, telemetryEventPort, loggingPort, clock) {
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
                recorder.recordFailure(OperationErrorType.AUTH_UNAUTHENTICATED, "origin_uid_mismatch")
                return WorkerRunResult.failure()
            }

            return try {
                val uploadLocalFirst = inputData.getBoolean(KEY_UPLOAD_LOCAL_FIRST, true)
                loggingPort.debug(TAG, "Starting initial sync worker, uploadLocalFirst=$uploadLocalFirst")

                when (val syncResult =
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
                        },
                    )
                ) {
                    is StartCloudSyncResult.Started -> {
                        loggingPort.info(TAG, "Initial sync completed successfully")
                        // Synced-down media only carries metadata + encrypted remote URL; pull the bytes
                        // down and decrypt them so the gallery has local files to render.
                        cloudSyncTrigger.triggerMediaDownload()
                        WorkerRunResult.success()
                    }
                    is StartCloudSyncResult.SubscriptionRequired -> {
                        loggingPort.info(TAG, "Initial sync skipped: subscription required")
                        // Clean stop with no sync run: the WorkManager result
                        // stays success, but the outcome records the expected
                        // entitlement rejection (ENC-842).
                        recorder.recordFailure(OperationErrorType.AUTH_NOT_ENTITLED, "subscription_required")
                        WorkerRunResult.success()
                    }
                    is StartCloudSyncResult.Failed -> {
                        val error = syncResult.cause
                        loggingPort.error(TAG, "Initial sync failed", error)
                        val errorType = error.syncOperationErrorType()
                        recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, error))
                        WorkerRunResult.failure(
                            workDataOf(KEY_PROGRESS_STATUS to (error.message ?: "Unknown sync error")),
                        )
                    }
                }
            } catch (e: CancellationException) {
                loggingPort.info(TAG, "Initial sync worker cancelled")
                throw e
            } catch (e: IOException) {
                loggingPort.error(TAG, "Initial sync worker threw IOException", e)
                val errorType = e.syncOperationErrorType()
                recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, e))
                WorkerRunResult.retry()
            } catch (e: Exception) {
                loggingPort.error(TAG, "Initial sync worker threw exception", e)
                val errorType = e.syncOperationErrorType()
                recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, e))
                val cause = e.cause
                if (cause is IOException) {
                    WorkerRunResult.retry()
                } else {
                    WorkerRunResult.failure(
                        workDataOf(KEY_PROGRESS_STATUS to (e.message ?: "Sync process threw exception")),
                    )
                }
            }
        }

    }
