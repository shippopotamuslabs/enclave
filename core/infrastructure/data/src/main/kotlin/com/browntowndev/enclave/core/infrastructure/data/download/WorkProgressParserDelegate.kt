package com.browntowndev.enclave.core.infrastructure.data.download
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.DownloadProgressUpdate
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus

internal class WorkProgressParserDelegate(
    private val sessionManager: DownloadSessionState,
    private val logger: LoggingPort,
    private val succeededDelegate: WorkProgressParserSucceededDelegate,
    private val runningDelegate: WorkProgressParserRunningDelegate,
) {
    fun parseSucceededState(
        workInfo: ObservedDownloadWork,
        workerStage: String?,
        currentDownloads: List<FileProgress>,
    ): DownloadProgressUpdate? =
        // In a two-worker chain, only FINALIZE success is terminal
        if (workerStage == DownloadWorkKeys.STAGE_DOWNLOAD) {
            parseSucceededDownload(workInfo, currentDownloads)
        } else {
            // FINALIZE success (or legacy single-worker) is terminal
            succeededDelegate.parseSucceeded(workInfo, currentDownloads)
        }

    fun parseRunningState(
        workInfo: ObservedDownloadWork,
        workerStage: String?,
        currentDownloads: List<FileProgress>,
    ): DownloadProgressUpdate =
        // Finalizer running means bytes are done, just finalizing registry
        if (workerStage == DownloadWorkKeys.STAGE_FINALIZE) {
            buildFinalizingUpdate(workInfo, currentDownloads)
        } else {
            runningDelegate.parseRunning(workInfo, currentDownloads)
        }

    fun parseCancelled(workInfo: ObservedDownloadWork): DownloadProgressUpdate? {
        val workSessionId = workInfo.outputData.getString(DownloadWorkKeys.KEY_SESSION_ID)
        return if (sessionManager.isSessionStale(workSessionId)) {
            logger.warning(WORK_PROGRESS_PARSER_TAG, "Ignoring stale CANCELLED: workSessionId=$workSessionId")
            null
        } else {
            DownloadProgressUpdate(status = DownloadStatus.PAUSED)
        }
    }

    /**
     * SUCCEEDED download worker is intermediate - not terminal in a two-worker chain.
     * Return null so the UI waits for the finalizer to complete.
     */
    fun parseSucceededDownload(
        workInfo: ObservedDownloadWork,
        currentDownloads: List<FileProgress>,
    ): DownloadProgressUpdate? {
        val workSessionId = workInfo.outputData.getString(DownloadWorkKeys.KEY_SESSION_ID)
        if (sessionManager.isSessionStale(workSessionId)) {
            logger.warning(WORK_PROGRESS_PARSER_TAG, "Ignoring stale SUCCEEDED download worker: sessionId=$workSessionId")
            return null
        }
        // Download worker succeeded but finalizer hasn't run yet.
        // Preserve current progress but don't emit READY.
        logger.debug(
            WORK_PROGRESS_PARSER_TAG,
            "Download worker SUCCEEDED (intermediate) – waiting for finalizer, sessionId=$workSessionId",
        )
        return buildFinalizingUpdate(
            workInfo = workInfo,
            currentDownloads = currentDownloads,
        )
    }

    fun buildFinalizingUpdate(
        workInfo: ObservedDownloadWork,
        currentDownloads: List<FileProgress>,
    ): DownloadProgressUpdate {
        val postProcessProgress = succeededDelegate.readPostProcessProgress(workInfo)
        return DownloadProgressUpdate(
            status = DownloadStatus.FINALIZING,
            overallProgress = postProcessProgress ?: 1.0f,
            modelsComplete = currentDownloads.size,
            modelsTotal = currentDownloads.size,
            currentDownloads =
                currentDownloads.map { file ->
                    if (succeededDelegate.requiresPostProcessing(file) && file.status != FileStatus.FAILED) {
                        file.copy(
                            bytesDownloaded = file.totalBytes,
                            status = FileStatus.COMPLETE,
                        )
                    } else {
                        file
                    }
                },
            clearSession = false,
            postProcessProgress = postProcessProgress,
        )
    }
}
