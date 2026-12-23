package com.browntowndev.enclave.core.infrastructure.data.download

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import androidx.annotation.Keep
import androidx.hilt.work.HiltWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.download.DownloadModelFilesUseCase
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DownloadHttpErrors
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryCoroutineWorker
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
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
    ) : TelemetryCoroutineWorker(context, params, telemetryEventPort, logger, clock) {
        override val telemetryOperationName: String = OPERATION_NAME
        override val telemetryTag: String = TAG

        override val telemetryRetryFallbackMessage: String = "download_retry"

        override val telemetryFailureFallbackMessage: String = "download_failed"

        companion object {
            private const val TAG = "ModelDownloadWorker"
            const val OPERATION_NAME = "model.download"

            // Worker stage constant (shared keys are in DownloadWorkKeys)
            const val STAGE_DOWNLOAD = DownloadWorkKeys.STAGE_DOWNLOAD

            // ENC-782: singleton Json (identical config to the former
            // per-invocation allocation in parseDownloadSpecs).
            private val json = Json { ignoreUnknownKeys = true }
        }

        /**
         * Per-run inputs threaded through the outcome handlers, mirroring
         * DownloadFinalizeWorker's FinalizeInputs. Recorder and outcome stay
         * separate parameters at the handler boundaries.
         */
        private data class DownloadRunContext(
            val sessionId: String,
            val requestKind: String,
            val targetModelId: String?,
            val uniqueSpecs: List<DownloadFileSpec>,
        )

        override suspend fun runWork(recorder: WorkerFailureRecorder): WorkerRunResult {
            promoteToForegroundOrRetry(recorder)?.let { return it }

            val requestKind = inputData.getString(DownloadWorkKeys.KEY_REQUEST_KIND) ?: ""
            val sessionId =
                inputData.getString(DownloadWorkKeys.KEY_SESSION_ID)
                    ?: return failWithError(
                        recorder,
                        "Missing required input: ${DownloadWorkKeys.KEY_SESSION_ID}",
                    )
            val targetModelId = inputData.getString(DownloadWorkKeys.KEY_TARGET_MODEL_ID)

            val specs = parseDownloadSpecs() ?: return noSpecsFailure(recorder)

            if (specs.isEmpty()) {
                logger.warning(TAG, "No valid file specs to download")
                return downloadSuccessResult(
                    sessionId = sessionId,
                    requestKind = requestKind,
                    targetModelId = targetModelId,
                    downloadedShasJson = "[]",
                )
            }

            val uniqueSpecs = specs.distinctBy { it.sha256 }
            val runContext =
                DownloadRunContext(
                    sessionId = sessionId,
                    requestKind = requestKind,
                    targetModelId = targetModelId,
                    uniqueSpecs = uniqueSpecs,
                )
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

            val preservedFailures = preservedFailures()

            return runDownloadWithProgress(
                recorder = recorder,
                runContext = runContext,
                targetDir = targetDir,
                preservedFailures = preservedFailures,
            )
        }

        private suspend fun runDownloadWithProgress(
            recorder: WorkerFailureRecorder,
            runContext: DownloadRunContext,
            targetDir: File,
            preservedFailures: Map<String, String>,
        ): WorkerRunResult =
            coroutineScope {
                val progressChannel = Channel<Unit>(Channel.CONFLATED)
                val progressCollector = launch { collectProgressUpdates(progressChannel) }

                try {
                    val outcome =
                        executeDownload(
                            sessionId = runContext.sessionId,
                            uniqueSpecs = runContext.uniqueSpecs,
                            targetDirPath = targetDir.absolutePath,
                            preservedFailures = preservedFailures,
                            progressChannel = progressChannel,
                        )

                    handleDownloadOutcome(
                        recorder = recorder,
                        outcome = outcome,
                        runContext = runContext,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleDownloadException(
                        e = e,
                        recorder = recorder,
                        sessionId = runContext.sessionId,
                        requestKind = runContext.requestKind,
                        targetModelId = runContext.targetModelId,
                    )
                } finally {
                    progressChannel.close()
                    progressCollector.join()
                }
            }

        private fun parseDownloadSpecs(): List<DownloadFileSpec>? {
            val filesJson = inputData.getString(DownloadWorkKeys.KEY_DOWNLOAD_FILES) ?: return null
            return try {
                json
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

        /**
         * Foreground promotion (ENC-842): returns the retry result to
         * stop with when promotion fails, or null to continue. The
         * generic catch retries (mirroring DownloadFinalizeWorker's
         * guarded promotion) instead of escaping doWork with no
         * outcome emitted.
         */
        private suspend fun promoteToForegroundOrRetry(recorder: WorkerFailureRecorder): WorkerRunResult? =
            try {
                notificationManager.createNotificationChannel()
                val cancelIntent =
                    WorkManager
                        .getInstance(applicationContext)
                        .createCancelPendingIntent(id)
                val foregroundInfo = notificationManager.createForegroundInfo(cancelIntent)
                setForeground(foregroundInfo)
                null
            } catch (e: ForegroundServiceStartNotAllowedException) {
                logger.warning(TAG, "Foreground not allowed (app not in foreground), returning retry: ${e.message}")
                recorder.recordFailure(DownloadHttpErrors.operationErrorType(e), "foreground_not_allowed", e)
                WorkerRunResult.retry()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warning(TAG, "Failed to promote download worker to foreground: ${e.message}")
                val errorType = DownloadHttpErrors.operationErrorType(e)
                recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, e))
                WorkerRunResult.retry()
            }

        private fun failWithError(
            recorder: WorkerFailureRecorder,
            errorMessage: String,
            sessionId: String? = null,
        ): WorkerRunResult {
            recorder.recordFailure(OperationErrorType.VALIDATION_FAILED, "missing_session_id")
            return WorkerRunResult.failure(
                workDataOf(
                    DownloadWorkKeys.KEY_ERROR_MESSAGE to errorMessage,
                    DownloadWorkKeys.KEY_WORKER_STAGE to STAGE_DOWNLOAD,
                    DownloadWorkKeys.KEY_SESSION_ID to (sessionId ?: ""),
                ),
            )
        }

        private fun noSpecsFailure(recorder: WorkerFailureRecorder): WorkerRunResult {
            logger.error(TAG, "No download files specified (key ${DownloadWorkKeys.KEY_DOWNLOAD_FILES} not found)")
            recorder.recordFailure(OperationErrorType.VALIDATION_FAILED, "no_files_specified")
            return WorkerRunResult.failure(workDataOf(DownloadWorkKeys.KEY_ERROR_MESSAGE to "No files specified"))
        }

        private fun downloadSuccessResult(
            sessionId: String,
            requestKind: String,
            targetModelId: String?,
            downloadedShasJson: String,
        ): WorkerRunResult =
            WorkerRunResult.success(
                workDataOf(
                    DownloadWorkKeys.KEY_SESSION_ID to sessionId,
                    DownloadWorkKeys.KEY_REQUEST_KIND to requestKind,
                    DownloadWorkKeys.KEY_WORKER_STAGE to STAGE_DOWNLOAD,
                    DownloadWorkKeys.KEY_DOWNLOADED_SHAS to downloadedShasJson,
                    DownloadWorkKeys.KEY_TARGET_MODEL_ID to (targetModelId ?: ""),
                ),
            )

        private fun preservedFailures(): Map<String, String> =
            progressTracker
                .getFileStates()
                .filterValues { it.status == FileStatus.FAILED && DownloadHttpErrors.isNonRetryable(it.error) }
                .mapValues { (_, state) -> state.error ?: "Download failed" }

        private suspend fun collectProgressUpdates(progressChannel: Channel<Unit>) {
            for (_ in progressChannel) {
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

        private suspend fun trySetProgressOrLog(failureMessage: String) {
            try {
                setProgress(progressTracker.serializeToWorkData())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warning(TAG, "$failureMessage: ${e.message}")
            }
        }

        private suspend fun executeDownload(
            sessionId: String,
            uniqueSpecs: List<DownloadFileSpec>,
            targetDirPath: String,
            preservedFailures: Map<String, String>,
            progressChannel: Channel<Unit>,
        ): DownloadModelFilesUseCase.Outcome =
            downloadModelFilesUseCase(
                specs = uniqueSpecs,
                targetDirPath = targetDirPath,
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
                    trySetProgressOrLog("Failed to force progress update")
                    progressChannel.trySend(Unit)
                },
            )

        private suspend fun handleDownloadOutcome(
            recorder: WorkerFailureRecorder,
            outcome: DownloadModelFilesUseCase.Outcome,
            runContext: DownloadRunContext,
        ): WorkerRunResult {
            outcome.failuresBySha.forEach { (sha, message) ->
                progressTracker.updateFileState(runContext.sessionId, sha) {
                    it.copy(status = FileStatus.FAILED, error = message)
                }
            }
            return if (outcome.failuresBySha.isEmpty()) {
                logger.info(TAG, "All ${runContext.uniqueSpecs.size} unique file specs downloaded successfully")
                val shasJson = Json.encodeToString(outcome.downloadedShas)
                downloadSuccessResult(
                    sessionId = runContext.sessionId,
                    requestKind = runContext.requestKind,
                    targetModelId = runContext.targetModelId,
                    downloadedShasJson = shasJson,
                )
            } else {
                handleFailedOutcome(
                    recorder = recorder,
                    outcome = outcome,
                    runContext = runContext,
                )
            }
        }

        private suspend fun handleFailedOutcome(
            recorder: WorkerFailureRecorder,
            outcome: DownloadModelFilesUseCase.Outcome,
            runContext: DownloadRunContext,
        ): WorkerRunResult {
            val currentAttempt = runAttemptCount
            val failedStates =
                progressTracker
                    .getFileStates()
                    .values
                    .filter { it.status == FileStatus.FAILED }
            val hasNonRetryableFailure = failedStates.any { DownloadHttpErrors.isNonRetryable(it.error) }
            // Classify by the same isNonRetryable predicate that
            // decides terminal vs retry below: when a
            // non-retryable failure caused the terminal branch,
            // it — not map iteration order — names the outcome.
            val selectedFailure =
                failedStates.firstOrNull { DownloadHttpErrors.isNonRetryable(it.error) }
                    ?: failedStates.firstOrNull()
            val failureErrorType = DownloadHttpErrors.operationErrorType(selectedFailure?.error)
            recorder.recordFailure(WorkerFailureContext.forAttempt(failureErrorType, currentAttempt))
            trySetProgressOrLog("Failed to flush terminal failure progress")
            return if (hasNonRetryableFailure || currentAttempt >= ModelConfig.MAX_RETRY_ATTEMPTS) {
                terminalFailureResult(
                    hasNonRetryableFailure = hasNonRetryableFailure,
                    currentAttempt = currentAttempt,
                    runContext = runContext,
                )
            } else {
                logger.warning(
                    TAG,
                    "Download completed with ${outcome.failuresBySha.size} failed out of " +
                        "${runContext.uniqueSpecs.size}, will retry (attempt $currentAttempt)",
                )
                WorkerRunResult.retry()
            }
        }

        private fun terminalFailureResult(
            hasNonRetryableFailure: Boolean,
            currentAttempt: Int,
            runContext: DownloadRunContext,
        ): WorkerRunResult {
            if (hasNonRetryableFailure) {
                logger.error(TAG, "Non-retryable download failure detected, failing permanently")
            } else {
                logger.error(TAG, "Max retry attempts ($currentAttempt) exceeded, failing permanently")
            }
            return WorkerRunResult.failure(
                workDataOf(
                    DownloadWorkKeys.KEY_ERROR_MESSAGE to
                        buildTerminalFailureMessage(progressTracker, currentAttempt + 1),
                    DownloadWorkKeys.KEY_REQUEST_KIND to runContext.requestKind,
                    DownloadWorkKeys.KEY_WORKER_STAGE to STAGE_DOWNLOAD,
                    DownloadWorkKeys.KEY_SESSION_ID to runContext.sessionId,
                    DownloadWorkKeys.KEY_TARGET_MODEL_ID to (runContext.targetModelId ?: ""),
                ),
            )
        }

        private fun handleDownloadException(
            e: Exception,
            recorder: WorkerFailureRecorder,
            sessionId: String,
            requestKind: String,
            targetModelId: String?,
        ): WorkerRunResult {
            logger.error(TAG, "Download error: ${e.message}", e)
            val errorType = DownloadHttpErrors.operationErrorType(e)
            recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, e))
            return if (runAttemptCount >= ModelConfig.MAX_RETRY_ATTEMPTS) {
                WorkerRunResult.failure(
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
                WorkerRunResult.retry()
            }
        }

        private suspend fun updateNotificationForeground() {
            val snapshot = progressTracker.computeOverallProgress()
            val cancelIntent =
                WorkManager
                    .getInstance(applicationContext)
                    .createCancelPendingIntent(id)
            val foregroundInfo =
                notificationManager.createForegroundInfoForSnapshot(
                    snapshot = snapshot,
                    cancelPendingIntent = cancelIntent,
                )
            setForegroundAsync(foregroundInfo)
        }
    }
