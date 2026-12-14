package com.browntowndev.enclave.core.infrastructure.data.download

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import androidx.annotation.Keep
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.browntowndev.enclave.application.usecase.download.DownloadModelFilesUseCase
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DownloadHttpErrors
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.error.FileDownloadException
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * WorkManager worker for downloading model files (ENC-521 thin adapter).
 * Owns foreground promotion, input parsing, progress tracking/reporting,
 * and Result mapping; per-file download orchestration lives in
 * [DownloadModelFilesUseCase]. SHA-256 integrity validation happens
 * during streaming download in the downloader adapter.
 */
@Keep
@HiltWorker
class ModelDownloadWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val logger: LoggingPort,
        private val notificationManager: DownloadNotificationManager,
        private val progressTracker: DownloadProgressTracker,
        private val downloadModelFilesUseCase: DownloadModelFilesUseCase,
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "ModelDownloadWorker"

            // Worker stage constant (shared keys are in DownloadWorkKeys)
            const val STAGE_DOWNLOAD = DownloadWorkKeys.STAGE_DOWNLOAD
        }

        override suspend fun doWork(): Result {
            notificationManager.createNotificationChannel()

            try {
                val cancelIntent =
                    WorkManager
                        .getInstance(applicationContext)
                        .createCancelPendingIntent(id)
                val foregroundInfo = notificationManager.createForegroundInfo(cancelIntent)
                setForeground(foregroundInfo)
            } catch (e: ForegroundServiceStartNotAllowedException) {
                logger.warning(TAG, "Foreground not allowed (app not in foreground), returning retry: ${e.message}")
                return Result.retry()
            }

            val requestKind = inputData.getString(DownloadWorkKeys.KEY_REQUEST_KIND) ?: ""
            val sessionId =
                inputData.getString(DownloadWorkKeys.KEY_SESSION_ID)
                    ?: return failWithError(
                        "Missing required input: ${DownloadWorkKeys.KEY_SESSION_ID}",
                    )
            val targetModelId = inputData.getString(DownloadWorkKeys.KEY_TARGET_MODEL_ID)

            val specs = parseDownloadSpecs()
            if (specs == null) {
                logger.error(TAG, "No download files specified (key ${DownloadWorkKeys.KEY_DOWNLOAD_FILES} not found)")
                logger.recordExceptionalFailure(TAG, "No files specified", FileDownloadException("No files specified"))
                return Result.failure(workDataOf(DownloadWorkKeys.KEY_ERROR_MESSAGE to "No files specified"))
            }

            if (specs.isEmpty()) {
                logger.warning(TAG, "No valid file specs to download")
                return Result.success(
                    workDataOf(
                        DownloadWorkKeys.KEY_SESSION_ID to sessionId,
                        DownloadWorkKeys.KEY_REQUEST_KIND to requestKind,
                        DownloadWorkKeys.KEY_WORKER_STAGE to STAGE_DOWNLOAD,
                        DownloadWorkKeys.KEY_DOWNLOADED_SHAS to "[]",
                        DownloadWorkKeys.KEY_TARGET_MODEL_ID to (targetModelId ?: ""),
                    ),
                )
            }

            val uniqueSpecs = specs.distinctBy { it.sha256 }
            logger.info(
                TAG,
                "Starting download of ${uniqueSpecs.size} unique file specs: ${uniqueSpecs.joinToString { it.remoteFileName }}",
            )

            progressTracker.initialize(
                sessionId = sessionId,
                specs = uniqueSpecs,
                preserveFailedStates = runAttemptCount > 0,
            )

            val targetDir = File(applicationContext.getExternalFilesDir(null), ModelConfig.MODELS_DIR)
            if (!targetDir.exists()) targetDir.mkdirs()

            val preservedFailures =
                progressTracker
                    .getFileStates()
                    .filterValues { it.status == FileStatus.FAILED && DownloadHttpErrors.isNonRetryable(it.error) }
                    .mapValues { (_, state) -> state.error ?: "Download failed" }

            return coroutineScope {
                val progressChannel = Channel<Unit>(Channel.CONFLATED)
                @Suppress("UnusedPrivateProperty")
                val progressCollector =
                    launch {
                        for (_unused in progressChannel) {
                            try {
                                setProgress(progressTracker.serializeToWorkData())
                                updateNotificationForeground()
                                progressTracker.markProgressUpdated()
                            } catch (e: Exception) {
                                logger.warning(TAG, "Failed to update progress: ${e.message}")
                            }
                        }
                    }

                try {
                    val outcome =
                        downloadModelFilesUseCase(
                            specs = uniqueSpecs,
                            targetDirPath = targetDir.absolutePath,
                            preservedFailures = preservedFailures,
                            onProgressUpdate = { spec, status, bytesDownloaded, totalBytes ->
                                progressTracker.updateFileState(sessionId, spec.sha256) {
                                    it.copy(
                                        status = status,
                                        bytesDownloaded = bytesDownloaded,
                                        totalBytes = totalBytes,
                                    )
                                }
                                if (progressTracker.shouldUpdateProgress()) {
                                    progressChannel.trySend(Unit)
                                }
                            },
                            onForceProgressUpdate = {
                                try {
                                    setProgress(progressTracker.serializeToWorkData())
                                } catch (e: Exception) {
                                    logger.warning(TAG, "Failed to force progress update: ${e.message}")
                                }
                                progressChannel.trySend(Unit)
                            },
                        )

                    outcome.failuresBySha.forEach { (sha, message) ->
                        progressTracker.updateFileState(sessionId, sha) {
                            it.copy(status = FileStatus.FAILED, error = message)
                        }
                    }

                    if (outcome.failuresBySha.isNotEmpty()) {
                        val currentAttempt = runAttemptCount
                        val hasNonRetryableFailure =
                            progressTracker
                                .getFileStates()
                                .values
                                .any { it.status == FileStatus.FAILED && DownloadHttpErrors.isNonRetryable(it.error) }
                        try {
                            setProgress(progressTracker.serializeToWorkData())
                        } catch (e: Exception) {
                            logger.warning(TAG, "Failed to flush terminal failure progress: ${e.message}")
                        }
                        if (hasNonRetryableFailure || currentAttempt >= ModelConfig.MAX_RETRY_ATTEMPTS) {
                            if (hasNonRetryableFailure) {
                                logger.error(TAG, "Non-retryable download failure detected, failing permanently")
                            } else {
                                logger.error(TAG, "Max retry attempts ($currentAttempt) exceeded, failing permanently")
                            }
                            val terminalMessage = buildTerminalFailureMessage(progressTracker, currentAttempt + 1)
                            // Terminal boundary (ENC-834): record exactly once so the failure
                            // reaches Crashlytics/OTLP when opted in. Retryable attempts
                            // above stay local-only.
                            logger.recordExceptionalFailure(TAG, terminalMessage, FileDownloadException(terminalMessage))
                            Result.failure(
                                workDataOf(
                                    DownloadWorkKeys.KEY_ERROR_MESSAGE to terminalMessage,
                                    DownloadWorkKeys.KEY_REQUEST_KIND to requestKind,
                                    DownloadWorkKeys.KEY_WORKER_STAGE to STAGE_DOWNLOAD,
                                    DownloadWorkKeys.KEY_SESSION_ID to sessionId,
                                    DownloadWorkKeys.KEY_TARGET_MODEL_ID to (targetModelId ?: ""),
                                ),
                            )
                        } else {
                            logger.warning(
                                TAG,
                                "Download completed with ${outcome.failuresBySha.size} failed out of " +
                                    "${uniqueSpecs.size}, will retry (attempt $currentAttempt)",
                            )
                            Result.retry()
                        }
                    } else {
                        logger.info(TAG, "All ${uniqueSpecs.size} unique file specs downloaded successfully")
                        val shasJson = Json.encodeToString(outcome.downloadedShas)
                        Result.success(
                            workDataOf(
                                DownloadWorkKeys.KEY_SESSION_ID to sessionId,
                                DownloadWorkKeys.KEY_REQUEST_KIND to requestKind,
                                DownloadWorkKeys.KEY_WORKER_STAGE to STAGE_DOWNLOAD,
                                DownloadWorkKeys.KEY_DOWNLOADED_SHAS to shasJson,
                                DownloadWorkKeys.KEY_TARGET_MODEL_ID to (targetModelId ?: ""),
                            ),
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.error(TAG, "Download error: ${e.message}", e)
                    if (runAttemptCount >= ModelConfig.MAX_RETRY_ATTEMPTS) {
                        val terminalMessage = "Download failed after ${runAttemptCount + 1} attempts: ${e.message}"
                        logger.recordExceptionalFailure(TAG, terminalMessage, e)
                        Result.failure(
                            workDataOf(
                                DownloadWorkKeys.KEY_ERROR_MESSAGE to terminalMessage,
                                DownloadWorkKeys.KEY_REQUEST_KIND to requestKind,
                                DownloadWorkKeys.KEY_WORKER_STAGE to STAGE_DOWNLOAD,
                                DownloadWorkKeys.KEY_SESSION_ID to sessionId,
                                DownloadWorkKeys.KEY_TARGET_MODEL_ID to (targetModelId ?: ""),
                            ),
                        )
                    } else {
                        Result.retry()
                    }
                } finally {
                    progressChannel.close()
                    progressCollector.join()
                }
            }
        }

        private fun parseDownloadSpecs(): List<DownloadFileSpec>? {
            val filesJson = inputData.getString(DownloadWorkKeys.KEY_DOWNLOAD_FILES) ?: return null
            return try {
                Json { ignoreUnknownKeys = true }
                    .decodeFromString<List<DownloadFileSpecDto>>(filesJson)
                    .map { it.toDomain() }
            } catch (e: Exception) {
                logger.error(TAG, "Failed to parse download files JSON: ${e.message}", e)
                null
            }
        }

        private fun buildTerminalFailureMessage(
            progressTracker: DownloadProgressTracker,
            attempts: Int,
        ): String {
            val failed =
                progressTracker
                    .getFileStates()
                    .values
                    .filter { it.status == FileStatus.FAILED }
            val firstFailure = failed.firstOrNull()
            return if (firstFailure != null) {
                val fileName = firstFailure.spec.localFileName
                val reason = firstFailure.error?.takeIf { it.isNotBlank() } ?: "Download failed"
                "Failed to download $fileName after $attempts attempts: $reason"
            } else {
                "Download failed after $attempts attempts"
            }
        }

        private fun failWithError(
            errorMessage: String,
            sessionId: String? = null,
        ): Result {
            logger.recordExceptionalFailure(TAG, errorMessage, FileDownloadException(errorMessage))
            return Result.failure(
                workDataOf(
                    DownloadWorkKeys.KEY_ERROR_MESSAGE to errorMessage,
                    DownloadWorkKeys.KEY_WORKER_STAGE to STAGE_DOWNLOAD,
                    DownloadWorkKeys.KEY_SESSION_ID to (sessionId ?: ""),
                ),
            )
        }

        private suspend fun updateNotificationForeground() {
            val snapshot = progressTracker.computeOverallProgress()
            val cancelIntent =
                WorkManager
                    .getInstance(applicationContext)
                    .createCancelPendingIntent(id)
            val foregroundInfo =
                notificationManager.createForegroundInfoForProgress(
                    progress = snapshot.overallProgress,
                    currentFile = snapshot.currentFile,
                    subText = progressTracker.buildSubText(),
                    cancelPendingIntent = cancelIntent,
                )
            setForegroundAsync(foregroundInfo)
        }
    }
