package com.browntowndev.enclave.core.infrastructure.data.download

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import androidx.annotation.Keep
import androidx.hilt.work.HiltWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.download.FinalizeDownloadUseCase
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DownloadHttpErrors
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryCoroutineWorker
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.formatBytes
import com.browntowndev.enclave.domain.util.suspendRunCatching
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Thin driving adapter (ENC-521): foreground promotion, input parsing,
 * extraction-progress reporting, and Result mapping. Finalization
 * workflow lives in [FinalizeDownloadUseCase].
 */
@Keep
@HiltWorker
class DownloadFinalizeWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted workerParams: WorkerParameters,
        private val finalizeDownloadUseCase: FinalizeDownloadUseCase,
        private val notificationManager: DownloadNotificationManager,
        private val logger: LoggingPort,
        private val telemetryEventPort: TelemetryEventPort,
        private val clock: Clock,
    ) : TelemetryCoroutineWorker(context, workerParams, telemetryEventPort, logger, clock) {
        override val telemetryOperationName: String = OPERATION_NAME
        override val telemetryTag: String = TAG

        override val telemetryRetryFallbackMessage: String = "finalize_retry"

        override val telemetryFailureFallbackMessage: String = "finalize_failed"

        companion object {
            private const val TAG = "DownloadFinalizeWorker"
            const val OPERATION_NAME = "model.finalize"
            private const val NOTIFICATION_TITLE = "Installing Models"
            private const val NOTIFICATION_UPDATE_INTERVAL_MS = 500L

            // Request kinds (matching domain model)
            const val REQUEST_INITIALIZE = "INITIALIZE_MODELS"
            const val REQUEST_RESTORE = "RESTORE_SOFT_DELETED_MODEL"
        }

        private var lastNotificationUpdateMs = 0L

        override suspend fun runWork(recorder: WorkerFailureRecorder): WorkerRunResult {
            try {
                notificationManager.createNotificationChannel()
                val cancelIntent =
                    WorkManager
                        .getInstance(applicationContext)
                        .createCancelPendingIntent(id)
                setForeground(
                    notificationManager.createForegroundInfo(
                        cancelPendingIntent = cancelIntent,
                        title = NOTIFICATION_TITLE,
                    ),
                )
            } catch (e: ForegroundServiceStartNotAllowedException) {
                logger.warning(TAG, "Foreground not allowed (app not in foreground), returning retry: ${e.message}")
                recorder.recordFailure(DownloadHttpErrors.operationErrorType(e), "foreground_not_allowed", e)
                return WorkerRunResult.retry()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warning(TAG, "Failed to promote finalize worker to foreground: ${e.message}")
            }

            return try {
                suspendRunCatching {
                    setProgress(
                        workDataOf(
                            DownloadWorkKeys.KEY_WORKER_STAGE to DownloadWorkKeys.STAGE_FINALIZE,
                        ),
                    )
                }

                val sessionId =
                    inputData.getString(DownloadWorkKeys.KEY_SESSION_ID)
                        ?: return failWithError(
                            recorder,
                            "Missing required input: ${DownloadWorkKeys.KEY_SESSION_ID}",
                            failure = WorkerFailureContext(OperationErrorType.VALIDATION_FAILED, "missing_session_id"),
                        )

                val requestKindStr =
                    inputData.getString(DownloadWorkKeys.KEY_REQUEST_KIND)
                        ?: return failWithError(
                            recorder,
                            "Missing required input: ${DownloadWorkKeys.KEY_REQUEST_KIND}",
                            sessionId,
                            "",
                            failure = WorkerFailureContext(OperationErrorType.VALIDATION_FAILED, "missing_request_kind"),
                        )

                val requestKind =
                    when (requestKindStr) {
                        REQUEST_INITIALIZE -> FinalizeDownloadUseCase.RequestKind.INITIALIZE
                        REQUEST_RESTORE -> FinalizeDownloadUseCase.RequestKind.RESTORE
                        else ->
                            return failWithError(
                                recorder,
                                "Unknown request kind: $requestKindStr",
                                sessionId,
                                requestKindStr,
                                failure =
                                    WorkerFailureContext(
                                        OperationErrorType.VALIDATION_FAILED,
                                        "unknown_request_kind",
                                    ),
                            )
                    }

                val downloadedShasJson = inputData.getString(DownloadWorkKeys.KEY_DOWNLOADED_SHAS) ?: "[]"
                val localInstallShasJson = inputData.getString(DownloadWorkKeys.KEY_LOCAL_INSTALL_SHAS) ?: "[]"
                val downloadedShas = (parseShas(downloadedShasJson) + parseShas(localInstallShasJson)).distinct()
                val targetModelId =
                    inputData.getString(DownloadWorkKeys.KEY_TARGET_MODEL_ID)?.let { LocalModelId(it) }
                val localOnly = inputData.getBoolean(DownloadWorkKeys.KEY_LOCAL_ONLY, false)
                val catalogSource =
                    if (localOnly) {
                        FinalizeDownloadUseCase.CatalogSource.PERSISTED_LOCAL_ONLY
                    } else {
                        FinalizeDownloadUseCase.CatalogSource.REMOTE_WITH_RETRY
                    }

                logger.info(
                    TAG,
                    "Finalizing download: sessionId=$sessionId, requestKind=$requestKindStr, " +
                        "shas=${downloadedShas.size}, localOnly=$localOnly",
                )

                val modelsDirPath =
                    File(applicationContext.getExternalFilesDir(null), ModelConfig.MODELS_DIR).absolutePath

                when (
                    val outcome =
                        finalizeDownloadUseCase(
                            requestKind = requestKind,
                            downloadedShas = downloadedShas,
                            targetModelId = targetModelId,
                            modelsDirPath = modelsDirPath,
                            runAttemptCount = runAttemptCount,
                            catalogSource = catalogSource,
                            onInstallProgress = { displayName, bytesExtracted, totalBytes ->
                                updateInstallProgress(displayName, bytesExtracted, totalBytes)
                            },
                        )
                ) {
                    FinalizeDownloadUseCase.Outcome.Success -> successResult(sessionId, requestKindStr)
                    is FinalizeDownloadUseCase.Outcome.Retry -> {
                        // Classify by the carried fetch cause (message
                        // fallback) instead of a blanket UNKNOWN, so retry
                        // telemetry distinguishes 5xx/timeout/offline (ENC-834).
                        val errorType =
                            outcome.cause?.let { DownloadHttpErrors.operationErrorType(it) }
                                ?: DownloadHttpErrors.operationErrorType(outcome.message)
                        recorder.recordFailure(WorkerFailureContext(errorType, errorType.code, outcome.cause))
                        WorkerRunResult.retry()
                    }
                    is FinalizeDownloadUseCase.Outcome.Failure -> {
                        val errorType =
                            outcome.cause?.let { DownloadHttpErrors.operationErrorType(it) }
                                ?: DownloadHttpErrors.operationErrorType(outcome.message)
                        failWithError(
                            recorder,
                            outcome.message,
                            sessionId,
                            requestKindStr,
                            failure = WorkerFailureContext(errorType, errorType.code, outcome.cause),
                        )
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error(TAG, "Finalization error: ${e.message}", e)
                val errorType = DownloadHttpErrors.operationErrorType(e)
                val failure = WorkerFailureContext.forAttempt(errorType, runAttemptCount, e)
                if (runAttemptCount >= ModelConfig.MAX_RETRY_ATTEMPTS) {
                    failWithError(
                        recorder,
                        "Finalization failed after ${runAttemptCount + 1} attempts: ${e.message}",
                        failure = failure,
                    )
                } else {
                    recorder.recordFailure(failure)
                    WorkerRunResult.retry()
                }
            }
        }

        private fun successResult(
            sessionId: String,
            requestKind: String,
        ): WorkerRunResult =
            WorkerRunResult.success(
                workDataOf(
                    DownloadWorkKeys.KEY_SESSION_ID to sessionId,
                    DownloadWorkKeys.KEY_REQUEST_KIND to requestKind,
                    DownloadWorkKeys.KEY_WORKER_STAGE to DownloadWorkKeys.STAGE_FINALIZE,
                ),
            )

        private suspend fun updateInstallProgress(
            displayName: String,
            bytesExtracted: Long,
            totalBytes: Long,
        ) {
            suspendRunCatching {
                setProgress(
                    workDataOf(
                        DownloadWorkKeys.KEY_WORKER_STAGE to DownloadWorkKeys.STAGE_FINALIZE,
                        com.browntowndev.enclave.domain.model.download.DownloadKey.POST_PROCESS_BYTES.key to bytesExtracted,
                        com.browntowndev.enclave.domain.model.download.DownloadKey.POST_PROCESS_TOTAL.key to totalBytes,
                    ),
                )
            }
            updateExtractionNotification(displayName, bytesExtracted, totalBytes)
        }

        private fun updateExtractionNotification(
            displayName: String,
            bytesExtracted: Long,
            totalBytes: Long,
        ) {
            val now = System.currentTimeMillis()
            val isComplete = totalBytes > 0 && bytesExtracted >= totalBytes
            if (!isComplete && now - lastNotificationUpdateMs < NOTIFICATION_UPDATE_INTERVAL_MS) return
            lastNotificationUpdateMs = now
            runCatching {
                val cancelIntent =
                    WorkManager
                        .getInstance(applicationContext)
                        .createCancelPendingIntent(id)
                val progress =
                    if (totalBytes > 0) {
                        (bytesExtracted.toDouble() / totalBytes).toFloat().coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                setForegroundAsync(
                    notificationManager.createForegroundInfoForProgress(
                        progress = progress,
                        currentFile = "Unzipping $displayName",
                        subText = "${formatBytes(bytesExtracted)} / ${formatBytes(totalBytes)}",
                        cancelPendingIntent = cancelIntent,
                        title = NOTIFICATION_TITLE,
                    ),
                )
            }
        }

        private fun parseShas(json: String): List<String> =
            try {
                Json.decodeFromString(json)
            } catch (e: Exception) {
                logger.warning(TAG, "Failed to parse SHAs JSON: ${e.message}")
                emptyList()
            }

        private fun failWithError(
            recorder: WorkerFailureRecorder,
            errorMessage: String,
            sessionId: String = "",
            requestKind: String = "",
            failure: WorkerFailureContext,
        ): WorkerRunResult {
            recorder.recordFailure(failure)
            return WorkerRunResult.failure(
                workDataOf(
                    DownloadWorkKeys.KEY_ERROR_MESSAGE to errorMessage,
                    DownloadWorkKeys.KEY_SESSION_ID to sessionId,
                    DownloadWorkKeys.KEY_REQUEST_KIND to requestKind,
                    DownloadWorkKeys.KEY_WORKER_STAGE to DownloadWorkKeys.STAGE_FINALIZE,
                ),
            )
        }
    }
