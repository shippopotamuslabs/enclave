package com.browntowndev.enclave.core.infrastructure.data.download
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.DownloadKey
import com.browntowndev.enclave.domain.model.download.DownloadProgressUpdate
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.util.Clock

internal const val WORK_PROGRESS_PARSER_TAG = "WorkProgressParser"

internal const val WIFI_BLOCKED_THRESHOLD_MS = 5_000L

internal class WorkProgressParserSucceededDelegate(
    private val sessionManager: DownloadSessionState,
    private val clock: Clock,
    private val logger: LoggingPort,
    private val runningDelegate: WorkProgressParserRunningDelegate,
) {
    @Volatile
    var firstEnqueuedTime: Long? = null

    fun resetEnqueuedTimerIfNeeded(state: ObservedDownloadState) {
        // Reset the ENQUEUED debounce timer whenever the worker leaves ENQUEUED state.
        if (state != ObservedDownloadState.ENQUEUED) {
            firstEnqueuedTime = null
        }
    }

    fun parseSucceeded(
        workInfo: ObservedDownloadWork,
        currentDownloads: List<FileProgress>,
    ): DownloadProgressUpdate? {
        val workSessionId = workInfo.outputData.getString(DownloadWorkKeys.KEY_SESSION_ID)

        if (sessionManager.isSessionStale(workSessionId)) {
            logger.warning(WORK_PROGRESS_PARSER_TAG, "Ignoring stale SUCCEEDED: workSessionId=$workSessionId")
            return null
        }

        // SHA-256 validation is now done during streaming download in HttpFileDownloader.
        // If the work succeeded, we can assume files are valid.
        // Calculate final progress - all models complete
        val totalModels = currentDownloads.size
        return DownloadProgressUpdate(
            status = DownloadStatus.READY,
            overallProgress = 1.0f,
            modelsComplete = totalModels,
            modelsTotal = totalModels,
            currentDownloads =
                currentDownloads.map { file ->
                    if (requiresPostProcessing(file)) {
                        file.copy(
                            bytesDownloaded = file.totalBytes,
                            status = FileStatus.COMPLETE,
                        )
                    } else {
                        file
                    }
                },
            clearSession = true,
            postProcessProgress = 1.0f,
        )
    }

    fun parseFailed(
        workInfo: ObservedDownloadWork,
        currentDownloads: List<FileProgress>,
    ): DownloadProgressUpdate? {
        val workSessionId = workInfo.outputData.getString(DownloadWorkKeys.KEY_SESSION_ID)

        // Ignore failures from old/stale sessions - these are from previous app runs
        if (sessionManager.isSessionStale(workSessionId)) {
            logger.warning(WORK_PROGRESS_PARSER_TAG, "Ignoring stale FAILED: workSessionId=$workSessionId")
            return null
        }

        val errorMessage = workInfo.outputData.getString(DownloadWorkKeys.KEY_ERROR_MESSAGE) ?: "Download failed"
        return DownloadProgressUpdate(
            status = DownloadStatus.ERROR,
            errorMessage = errorMessage,
            currentDownloads = currentDownloads,
            clearSession = true,
        )
    }

    /**
     * Returns WIFI_BLOCKED when the downloader has been ENQUEUED with an UNMETERED constraint
     * for longer than the debounce threshold, indicating the network constraint is genuinely unmet.
     * Returns CHECKING within the debounce window to avoid false positives during cold-start.
     */
    fun parseEnqueued(
        workInfo: ObservedDownloadWork,
        workerStage: String?,
        currentDownloads: List<FileProgress>,
    ): DownloadProgressUpdate {
        // WorkManager re-enqueues the work during retry backoff. While a file
        // is FAILED the UI must stay in ERROR (Retry visible); flipping to
        // CHECKING/WIFI_BLOCKED here made the Retry action vanish between
        // attempts even though nothing had resolved (ENC-835).
        val failedFile = runningDelegate.firstFailedFile(currentDownloads)
        if (failedFile != null) {
            return DownloadProgressUpdate(
                status = DownloadStatus.ERROR,
                currentDownloads = currentDownloads,
                errorMessage = runningDelegate.failedDownloadMessage(failedFile),
            )
        }
        if (workerStage != DownloadWorkKeys.STAGE_DOWNLOAD) {
            return DownloadProgressUpdate(status = DownloadStatus.CHECKING)
        }
        val now = clock.currentTimeMillis()
        val enqueuedTime = firstEnqueuedTime ?: now.also { firstEnqueuedTime = it }
        val elapsed = now - enqueuedTime
        val requiresUnmetered = workInfo.requiresUnmeteredNetwork
        return if (requiresUnmetered && elapsed >= WIFI_BLOCKED_THRESHOLD_MS) {
            DownloadProgressUpdate(status = DownloadStatus.WIFI_BLOCKED, waitingForUnmeteredNetwork = true)
        } else {
            DownloadProgressUpdate(status = DownloadStatus.CHECKING)
        }
    }

    fun unescapeProgressField(value: String): String = value.replace("%7C", "|")

    fun readPostProcessProgress(workInfo: ObservedDownloadWork): Float? {
        val progress = workInfo.progress
        return postProcessProgressFraction(
            totalBytes = progress.getLong(DownloadKey.POST_PROCESS_TOTAL.key, 0L),
            extractedBytes = progress.getLong(DownloadKey.POST_PROCESS_BYTES.key, 0L),
        )
    }

    fun requiresPostProcessing(file: FileProgress): Boolean = file.filename.endsWith(".zip", ignoreCase = true)
}
