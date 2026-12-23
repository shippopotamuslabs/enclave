package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.DownloadProgressUpdate
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.util.Clock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WorkProgressParser
    @Inject
    constructor(
        private val sessionManager: DownloadSessionState,
        private val clock: Clock,
        private val logger: LoggingPort,
    ) {
        private val runningDelegate =
            WorkProgressParserRunningDelegate(
                logger = logger,
                parseFileProgress = { data -> parseFileProgress(data) },
            )
        private val succeededDelegate =
            WorkProgressParserSucceededDelegate(
                sessionManager = sessionManager,
                clock = clock,
                logger = logger,
                runningDelegate = runningDelegate,
            )
        private val delegate =
            WorkProgressParserDelegate(
                sessionManager = sessionManager,
                logger = logger,
                succeededDelegate = succeededDelegate,
                runningDelegate = runningDelegate,
            )

        // Tracks when the downloader was first observed in ENQUEUED state.
        // Reset whenever the state transitions away from ENQUEUED.
        fun parse(
            workInfo: ObservedDownloadWork,
            currentDownloads: List<FileProgress>,
        ): DownloadProgressUpdate? {
            succeededDelegate.resetEnqueuedTimerIfNeeded(workInfo.state)

            // Derive worker stage: tags (always set at enqueue) take priority over
            // output/progress data (only set after the worker runs).
            val workerStage =
                resolveDownloadWorkerStage(
                    tags = workInfo.tags,
                    outputStage = {
                        runCatching { workInfo.outputData.getString(DownloadWorkKeys.KEY_WORKER_STAGE) }.getOrNull()
                    },
                    progressStage = {
                        runCatching { workInfo.progress.getString(DownloadWorkKeys.KEY_WORKER_STAGE) }.getOrNull()
                    },
                )

            return when (workInfo.state) {
                ObservedDownloadState.SUCCEEDED ->
                    delegate.parseSucceededState(workInfo = workInfo, workerStage = workerStage, currentDownloads = currentDownloads)
                // Both download and finalize failures are terminal
                ObservedDownloadState.FAILED -> succeededDelegate.parseFailed(workInfo, currentDownloads)
                ObservedDownloadState.RUNNING ->
                    delegate.parseRunningState(workInfo = workInfo, workerStage = workerStage, currentDownloads = currentDownloads)
                ObservedDownloadState.ENQUEUED -> succeededDelegate.parseEnqueued(workInfo, workerStage, currentDownloads)
                ObservedDownloadState.BLOCKED -> {
                    // BLOCKED = chain prerequisite not satisfied (always the finalizer waiting on the
                    // downloader, never a network-constraint issue). Return null so the UI preserves
                    // its current DOWNLOADING state instead of flipping to "Waiting for Wi-Fi".
                    logger.debug(WORK_PROGRESS_PARSER_TAG, "BLOCKED state (chain dependency) — preserving current UI state")
                    null
                }
                ObservedDownloadState.CANCELLED -> delegate.parseCancelled(workInfo)
                else -> null
            }
        }

        fun parseFileProgress(data: String): FileProgress? {
            val parts = data.split("|")
            // Check for at least 6 parts (0-5 indices) since we need sha256 at index 5
            if (parts.size < 6) {
                logger.warning(
                    WORK_PROGRESS_PARSER_TAG,
                    "[PARSE_ERROR] parseFileProgress: Not enough parts (need 6, got ${parts.size}): $data",
                )
                return null
            }

            return try {
                val filename = succeededDelegate.unescapeProgressField(parts[0])
                val bytesDownloaded = parts[1].toLong().coerceAtLeast(0L)
                val totalBytes = parts[2].toLong().coerceAtLeast(0L)
                val status = FileStatus.valueOf(parts[3])
                val speedMBs = parts[4].toDoubleOrNull()?.coerceAtLeast(0.0)
                val sha256 = parts[5]

                if (totalBytes in 1..<bytesDownloaded) return null

                FileProgress(
                    filename = filename,
                    sha256 = sha256,
                    modelTypes = emptyList(), // Will be merged from currentDownloads using sha256
                    bytesDownloaded = bytesDownloaded,
                    totalBytes = totalBytes,
                    status = status,
                    speedMBs = speedMBs,
                )
            } catch (e: Exception) {
                logger.warning(WORK_PROGRESS_PARSER_TAG, "Failed to parse file progress: $data", e)
                null
            }
        }
    }
