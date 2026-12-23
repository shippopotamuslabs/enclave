package com.browntowndev.enclave.core.infrastructure.data.download
import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.browntowndev.enclave.application.usecase.download.DownloadModelFilesUseCase
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DownloadHttpErrors
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

// ENC-943 (LongParameterList, 10 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class ModelDownloadWorkerOutcomeDelegate(
    private val logger: LoggingPort,
    private val notificationManager: DownloadNotificationManager,
    private val progressTracker: DownloadProgressTracker,
    private val downloadModelFilesUseCase: DownloadModelFilesUseCase,
    private val delegate: ModelDownloadWorkerDelegate,
    private val runAttemptCount: Int,
    private val inputData: Data,
    private val applicationContext: Context,
    private val id: UUID,
    private val setForeground: suspend (ForegroundInfo) -> Unit,
) {
    suspend fun executeDownload(
        sessionId: String,
        uniqueSpecs: List<DownloadFileSpec>,
        targetDir: ModelDownloadDir,
        preservedFailures: Map<String, String>,
        progressChannel: Channel<Unit>,
    ): DownloadModelFilesUseCase.Outcome =
        downloadModelFilesUseCase(
            specs = uniqueSpecs,
            targetDir = targetDir,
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
                delegate.trySetProgressOrLog("Failed to force progress update")
                progressChannel.trySend(Unit)
            },
        )

    suspend fun handleDownloadOutcome(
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
            logger.info(MODEL_DOWNLOAD_WORKER_TAG, "All ${runContext.uniqueSpecs.size} unique file specs downloaded successfully")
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

    fun downloadSuccessResult(
        sessionId: String,
        requestKind: String,
        targetModelId: String?,
        downloadedShasJson: String,
    ): WorkerRunResult =
        WorkerRunResult.success(
            workDataOf(
                DownloadWorkKeys.KEY_SESSION_ID to sessionId,
                DownloadWorkKeys.KEY_REQUEST_KIND to requestKind,
                DownloadWorkKeys.KEY_WORKER_STAGE to ModelDownloadWorker.STAGE_DOWNLOAD,
                DownloadWorkKeys.KEY_DOWNLOADED_SHAS to downloadedShasJson,
                DownloadWorkKeys.KEY_TARGET_MODEL_ID to (targetModelId ?: ""),
            ),
        )

    suspend fun handleFailedOutcome(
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
        delegate.trySetProgressOrLog("Failed to flush terminal failure progress")
        return if (hasNonRetryableFailure || currentAttempt >= ModelConfig.MAX_RETRY_ATTEMPTS) {
            terminalFailureResult(
                hasNonRetryableFailure = hasNonRetryableFailure,
                currentAttempt = currentAttempt,
                runContext = runContext,
            )
        } else {
            logger.warning(
                MODEL_DOWNLOAD_WORKER_TAG,
                "Download completed with ${outcome.failuresBySha.size} failed out of " +
                    "${runContext.uniqueSpecs.size}, will retry (attempt $currentAttempt)",
            )
            WorkerRunResult.retry()
        }
    }

    fun terminalFailureResult(
        hasNonRetryableFailure: Boolean,
        currentAttempt: Int,
        runContext: DownloadRunContext,
    ): WorkerRunResult {
        if (hasNonRetryableFailure) {
            logger.error(MODEL_DOWNLOAD_WORKER_TAG, "Non-retryable download failure detected, failing permanently")
        } else {
            logger.error(MODEL_DOWNLOAD_WORKER_TAG, "Max retry attempts ($currentAttempt) exceeded, failing permanently")
        }
        return WorkerRunResult.failure(
            workDataOf(
                DownloadWorkKeys.KEY_ERROR_MESSAGE to
                    delegate.buildTerminalFailureMessage(progressTracker, currentAttempt + 1),
                DownloadWorkKeys.KEY_REQUEST_KIND to runContext.requestKind,
                DownloadWorkKeys.KEY_WORKER_STAGE to ModelDownloadWorker.STAGE_DOWNLOAD,
                DownloadWorkKeys.KEY_SESSION_ID to runContext.sessionId,
                DownloadWorkKeys.KEY_TARGET_MODEL_ID to (runContext.targetModelId ?: ""),
            ),
        )
    }

    fun handleDownloadException(
        e: Exception,
        recorder: WorkerFailureRecorder,
        sessionId: String,
        requestKind: String,
        targetModelId: String?,
    ): WorkerRunResult {
        logger.error(MODEL_DOWNLOAD_WORKER_TAG, "Download error: ${e.message}", e)
        val errorType = DownloadHttpErrors.operationErrorType(e)
        recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, e))
        return if (runAttemptCount >= ModelConfig.MAX_RETRY_ATTEMPTS) {
            WorkerRunResult.failure(
                workDataOf(
                    DownloadWorkKeys.KEY_ERROR_MESSAGE to
                        "Download failed after ${runAttemptCount + 1} attempts: ${e.message}",
                    DownloadWorkKeys.KEY_REQUEST_KIND to requestKind,
                    DownloadWorkKeys.KEY_WORKER_STAGE to ModelDownloadWorker.STAGE_DOWNLOAD,
                    DownloadWorkKeys.KEY_SESSION_ID to sessionId,
                    DownloadWorkKeys.KEY_TARGET_MODEL_ID to (targetModelId ?: ""),
                ),
            )
        } else {
            WorkerRunResult.retry()
        }
    }

    fun parseDownloadSpecs(): List<DownloadFileSpec>? {
        val filesJson = inputData.getString(DownloadWorkKeys.KEY_DOWNLOAD_FILES) ?: return null
        return try {
            modelDownloadWorkerJson
                .decodeFromString<List<DownloadFileSpecDto>>(filesJson)
                .map { it.toDomain() }
        } catch (e: Exception) {
            logger.error(MODEL_DOWNLOAD_WORKER_TAG, "Failed to parse download files JSON: ${e.message}", e)
            null
        }
    }

    /**
     * Foreground promotion (ENC-842): returns the retry result to
     * stop with when promotion fails, or null to continue. The
     * generic catch retries (mirroring DownloadFinalizeWorker's
     * guarded promotion) instead of escaping doWork with no
     * outcome emitted.
     */
    suspend fun promoteToForegroundOrRetry(recorder: WorkerFailureRecorder): WorkerRunResult? =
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
            logger.warning(MODEL_DOWNLOAD_WORKER_TAG, "Foreground not allowed (app not in foreground), returning retry: ${e.message}")
            recorder.recordFailure(DownloadHttpErrors.operationErrorType(e), "foreground_not_allowed", e)
            WorkerRunResult.retry()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning(MODEL_DOWNLOAD_WORKER_TAG, "Failed to promote download worker to foreground: ${e.message}")
            val errorType = DownloadHttpErrors.operationErrorType(e)
            recorder.recordFailure(WorkerFailureContext.forAttempt(errorType, runAttemptCount, e))
            WorkerRunResult.retry()
        }

    fun failWithError(
        recorder: WorkerFailureRecorder,
        errorMessage: String,
        sessionId: String? = null,
    ): WorkerRunResult {
        recorder.recordFailure(OperationErrorType.VALIDATION_FAILED, "missing_session_id")
        return WorkerRunResult.failure(
            workDataOf(
                DownloadWorkKeys.KEY_ERROR_MESSAGE to errorMessage,
                DownloadWorkKeys.KEY_WORKER_STAGE to ModelDownloadWorker.STAGE_DOWNLOAD,
                DownloadWorkKeys.KEY_SESSION_ID to (sessionId ?: ""),
            ),
        )
    }

    fun noSpecsFailure(recorder: WorkerFailureRecorder): WorkerRunResult {
        logger.error(MODEL_DOWNLOAD_WORKER_TAG, "No download files specified (key ${DownloadWorkKeys.KEY_DOWNLOAD_FILES} not found)")
        recorder.recordFailure(OperationErrorType.VALIDATION_FAILED, "no_files_specified")
        return WorkerRunResult.failure(workDataOf(DownloadWorkKeys.KEY_ERROR_MESSAGE to "No files specified"))
    }
}
