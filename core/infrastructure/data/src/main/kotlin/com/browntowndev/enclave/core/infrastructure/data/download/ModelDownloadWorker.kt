package com.browntowndev.enclave.core.infrastructure.data.download

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import androidx.annotation.Keep
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.download.DownloadModelFilesUseCase
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DownloadHttpErrors
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.Clock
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
import java.util.UUID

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
        private val telemetryEventPort: TelemetryEventPort,
        private val clock: Clock,
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "ModelDownloadWorker"
            const val OPERATION_NAME = "model.download"

            // Worker stage constant (shared keys are in DownloadWorkKeys)
            const val STAGE_DOWNLOAD = DownloadWorkKeys.STAGE_DOWNLOAD
        }

        /**
         * Failure context captured at a failure site inside [runWork] and
         * consumed once by this wrapper (ENC-834). Reset on every
         * invocation so a re-run on the same instance cannot emit stale
         * or duplicate outcomes.
         */
        private var pendingFailure: DownloadFailureContext? = null

        /**
         * Worker-boundary emission wrapper (ENC-834): delegates to
         * [runWork], then emits exactly one [OperationOutcome] for the
         * invocation. Success emits SUCCESS; `Result.retry()` emits an
         * EXPECTED failure (never an exceptional record);
         * `Result.failure` emits an EXCEPTIONAL terminal failure and
         * records it exactly once via `recordExceptionalFailure`.
         * `CancellationException` propagates out of [runWork] and emits
         * nothing (WorkManager cancellation). No consent gating here:
         * the telemetry repository drops at persist while opted out
         * (ENC-672), same as inference outcome paths.
         */
        override suspend fun doWork(): Result {
            pendingFailure = null
            val startedMs = clock.currentTimeMillis()
            val result = runWork()
            emitOutcomeFor(result, startedMs)
            return result
        }

        private suspend fun runWork(): Result {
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
                recordFailure(DownloadHttpErrors.operationErrorType(e), "foreground_not_allowed", e)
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
                recordFailure(OperationErrorType.VALIDATION_FAILED, "no_files_specified")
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
                            } catch (e: CancellationException) {
                                throw e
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
                        val firstFailureError =
                            progressTracker
                                .getFileStates()
                                .values
                                .firstOrNull { it.status == FileStatus.FAILED }
                                ?.error
                        val failureErrorType = DownloadHttpErrors.operationErrorType(firstFailureError)
                        val boundedFailureMessage = "${failureErrorType.code} after ${currentAttempt + 1} attempts"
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
                            recordFailure(failureErrorType, boundedFailureMessage)
                            Result.failure(
                                workDataOf(
                                    DownloadWorkKeys.KEY_ERROR_MESSAGE to
                                        buildTerminalFailureMessage(progressTracker, currentAttempt + 1),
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
                            recordFailure(failureErrorType, boundedFailureMessage)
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
                    val errorType = DownloadHttpErrors.operationErrorType(e)
                    recordFailure(errorType, "${errorType.code} after ${runAttemptCount + 1} attempts", e)
                    if (runAttemptCount >= ModelConfig.MAX_RETRY_ATTEMPTS) {
                        Result.failure(
                            workDataOf(
                                DownloadWorkKeys.KEY_ERROR_MESSAGE to
                                    "Download failed after ${runAttemptCount + 1} attempts: ${e.message}",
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
            recordFailure(OperationErrorType.VALIDATION_FAILED, "missing_session_id")
            return Result.failure(
                workDataOf(
                    DownloadWorkKeys.KEY_ERROR_MESSAGE to errorMessage,
                    DownloadWorkKeys.KEY_WORKER_STAGE to STAGE_DOWNLOAD,
                    DownloadWorkKeys.KEY_SESSION_ID to (sessionId ?: ""),
                ),
            )
        }

        private fun recordFailure(
            errorType: OperationErrorType,
            boundedMessage: String,
            throwable: Throwable? = null,
        ) {
            pendingFailure = DownloadFailureContext(errorType, boundedMessage, throwable)
        }

        private suspend fun emitOutcomeFor(
            result: Result,
            startedMs: Long,
        ) {
            val nowMs = clock.currentTimeMillis()
            val latencyMs = (nowMs - startedMs).coerceAtLeast(0L)
            val outcome =
                when (result) {
                    is Result.Success ->
                        OperationOutcome(
                            eventId = UUID.randomUUID().toString(),
                            timestampMs = nowMs,
                            operationName = OPERATION_NAME,
                            outcome = OperationOutcomeKind.SUCCESS,
                            latencyMs = latencyMs,
                            retryAttempt = runAttemptCount,
                        )
                    is Result.Retry -> {
                        val failure =
                            pendingFailure
                                ?: DownloadFailureContext(OperationErrorType.UNKNOWN, "download_retry")
                        OperationOutcome(
                            eventId = UUID.randomUUID().toString(),
                            timestampMs = nowMs,
                            operationName = OPERATION_NAME,
                            outcome = OperationOutcomeKind.FAILURE,
                            failureClass = FailureClassification.EXPECTED,
                            errorType = failure.errorType,
                            errorMessage = failure.boundedMessage,
                            latencyMs = latencyMs,
                            retryAttempt = runAttemptCount,
                            isTerminal = false,
                        )
                    }
                    else -> {
                        val failure =
                            pendingFailure
                                ?: DownloadFailureContext(OperationErrorType.UNKNOWN, "download_failed")
                        OperationOutcome(
                            eventId = UUID.randomUUID().toString(),
                            timestampMs = nowMs,
                            operationName = OPERATION_NAME,
                            outcome = OperationOutcomeKind.FAILURE,
                            failureClass = FailureClassification.EXCEPTIONAL,
                            errorType = failure.errorType,
                            errorMessage = failure.boundedMessage,
                            latencyMs = latencyMs,
                            retryAttempt = runAttemptCount,
                            isTerminal = true,
                        )
                    }
                }
            val terminalThrowable =
                if (result is Result.Failure) {
                    pendingFailure?.throwable
                        ?: IllegalStateException(pendingFailure?.boundedMessage ?: "download_failed")
                } else {
                    null
                }
            DownloadWorkerTelemetry.emit(
                telemetryEventPort = telemetryEventPort,
                logger = logger,
                tag = TAG,
                outcome = outcome,
                terminalThrowable = terminalThrowable,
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
