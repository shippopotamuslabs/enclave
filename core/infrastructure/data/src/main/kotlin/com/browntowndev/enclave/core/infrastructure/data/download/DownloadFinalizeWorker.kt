package com.browntowndev.enclave.core.infrastructure.data.download

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import androidx.annotation.Keep
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.browntowndev.enclave.application.usecase.download.FinalizeDownloadUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.util.formatBytes
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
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
    ) : CoroutineWorker(context, workerParams) {
        companion object {
            private const val TAG = "DownloadFinalizeWorker"
            private const val NOTIFICATION_TITLE = "Installing Models"
            private const val NOTIFICATION_UPDATE_INTERVAL_MS = 500L

            // Request kinds (matching domain model)
            const val REQUEST_INITIALIZE = "INITIALIZE_MODELS"
            const val REQUEST_RESTORE = "RESTORE_SOFT_DELETED_MODEL"
        }

        private var lastNotificationUpdateMs = 0L

        override suspend fun doWork(): Result {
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
                return Result.retry()
            } catch (e: Exception) {
                logger.warning(TAG, "Failed to promote finalize worker to foreground: ${e.message}")
            }

            return try {
                runCatching {
                    setProgress(
                        workDataOf(
                            DownloadWorkKeys.KEY_WORKER_STAGE to DownloadWorkKeys.STAGE_FINALIZE,
                        ),
                    )
                }

                val sessionId =
                    inputData.getString(DownloadWorkKeys.KEY_SESSION_ID)
                        ?: return failWithError("Missing required input: ${DownloadWorkKeys.KEY_SESSION_ID}")

                val requestKindStr =
                    inputData.getString(DownloadWorkKeys.KEY_REQUEST_KIND)
                        ?: return failWithError(
                            "Missing required input: ${DownloadWorkKeys.KEY_REQUEST_KIND}",
                            sessionId,
                            "",
                        )

                val requestKind =
                    when (requestKindStr) {
                        REQUEST_INITIALIZE -> FinalizeDownloadUseCase.RequestKind.INITIALIZE
                        REQUEST_RESTORE -> FinalizeDownloadUseCase.RequestKind.RESTORE
                        else -> return failWithError("Unknown request kind: $requestKindStr", sessionId, requestKindStr)
                    }

                val downloadedShasJson = inputData.getString(DownloadWorkKeys.KEY_DOWNLOADED_SHAS) ?: "[]"
                val downloadedShas = parseShas(downloadedShasJson)
                val targetModelId =
                    inputData.getString(DownloadWorkKeys.KEY_TARGET_MODEL_ID)?.let { LocalModelId(it) }

                logger.info(TAG, "Finalizing download: sessionId=$sessionId, requestKind=$requestKindStr, shas=${downloadedShas.size}")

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
                            onInstallProgress = { displayName, bytesExtracted, totalBytes ->
                                updateInstallProgress(displayName, bytesExtracted, totalBytes)
                            },
                        )
                ) {
                    FinalizeDownloadUseCase.Outcome.Success -> successResult(sessionId, requestKindStr)
                    FinalizeDownloadUseCase.Outcome.Retry -> Result.retry()
                    is FinalizeDownloadUseCase.Outcome.Failure ->
                        failWithError(outcome.message, sessionId, requestKindStr)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error(TAG, "Finalization error: ${e.message}", e)
                if (runAttemptCount >= ModelConfig.MAX_RETRY_ATTEMPTS) {
                    failWithError(
                        "Finalization failed after ${runAttemptCount + 1} attempts: ${e.message}",
                        throwable = e,
                    )
                } else {
                    Result.retry()
                }
            }
        }

        private fun successResult(
            sessionId: String,
            requestKind: String,
        ): Result =
            Result.success(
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
            runCatching {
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
            errorMessage: String,
            sessionId: String = "",
            requestKind: String = "",
            throwable: Throwable? = null,
        ): Result {
            // Terminal boundary (ENC-834): record exactly once so the failure
            // reaches Crashlytics/OTLP when opted in.
            logger.recordExceptionalFailure(TAG, errorMessage, throwable ?: IllegalStateException(errorMessage))
            return Result.failure(
                workDataOf(
                    DownloadWorkKeys.KEY_ERROR_MESSAGE to errorMessage,
                    DownloadWorkKeys.KEY_SESSION_ID to sessionId,
                    DownloadWorkKeys.KEY_REQUEST_KIND to requestKind,
                    DownloadWorkKeys.KEY_WORKER_STAGE to DownloadWorkKeys.STAGE_FINALIZE,
                ),
            )
        }
    }
