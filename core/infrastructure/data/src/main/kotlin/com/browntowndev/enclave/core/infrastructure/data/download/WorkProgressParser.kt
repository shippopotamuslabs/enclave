package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.DownloadKey
import com.browntowndev.enclave.domain.model.download.DownloadProgressUpdate
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.formatEta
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
        companion object {
            private const val TAG = "WorkProgressParser"
            private const val WIFI_BLOCKED_THRESHOLD_MS = 5_000L
        }

        // Tracks when the downloader was first observed in ENQUEUED state.
        // Reset whenever the state transitions away from ENQUEUED.
        @Volatile
        private var firstEnqueuedTime: Long? = null

        fun parse(
            workInfo: ObservedDownloadWork,
            currentDownloads: List<FileProgress>,
        ): DownloadProgressUpdate? {
            resetEnqueuedTimerIfNeeded(workInfo.state)

            // Derive worker stage: tags (always set at enqueue) take priority over
            // output/progress data (only set after the worker runs).
            val workerStage = resolveWorkerStage(workInfo)

            return when (workInfo.state) {
                ObservedDownloadState.SUCCEEDED ->
                    parseSucceededState(workInfo = workInfo, workerStage = workerStage, currentDownloads = currentDownloads)
                // Both download and finalize failures are terminal
                ObservedDownloadState.FAILED -> parseFailed(workInfo, currentDownloads)
                ObservedDownloadState.RUNNING ->
                    parseRunningState(workInfo = workInfo, workerStage = workerStage, currentDownloads = currentDownloads)
                ObservedDownloadState.ENQUEUED -> parseEnqueued(workInfo, workerStage, currentDownloads)
                ObservedDownloadState.BLOCKED -> {
                    // BLOCKED = chain prerequisite not satisfied (always the finalizer waiting on the
                    // downloader, never a network-constraint issue). Return null so the UI preserves
                    // its current DOWNLOADING state instead of flipping to "Waiting for Wi-Fi".
                    logger.debug(TAG, "BLOCKED state (chain dependency) — preserving current UI state")
                    null
                }
                ObservedDownloadState.CANCELLED -> parseCancelled(workInfo)
                else -> null
            }
        }

        private fun resetEnqueuedTimerIfNeeded(state: ObservedDownloadState) {
            // Reset the ENQUEUED debounce timer whenever the worker leaves ENQUEUED state.
            if (state != ObservedDownloadState.ENQUEUED) {
                firstEnqueuedTime = null
            }
        }

        private fun resolveWorkerStage(workInfo: ObservedDownloadWork): String? {
            val tagStage = workerStageFromTags(workInfo)
            return tagStage
                ?: runCatching { workInfo.outputData.getString(DownloadWorkKeys.KEY_WORKER_STAGE) }.getOrNull()
                ?: runCatching { workInfo.progress.getString(DownloadWorkKeys.KEY_WORKER_STAGE) }.getOrNull()
        }

        private fun workerStageFromTags(workInfo: ObservedDownloadWork): String? =
            try {
                when {
                    workInfo.tags.any { it == ModelDownloadWorker::class.java.name } -> DownloadWorkKeys.STAGE_DOWNLOAD
                    workInfo.tags.any { it == DownloadFinalizeWorker::class.java.name } -> DownloadWorkKeys.STAGE_FINALIZE
                    else -> null
                }
            } catch (_: Exception) {
                null
            }

        private fun parseSucceededState(
            workInfo: ObservedDownloadWork,
            workerStage: String?,
            currentDownloads: List<FileProgress>,
        ): DownloadProgressUpdate? =
            // In a two-worker chain, only FINALIZE success is terminal
            if (workerStage == DownloadWorkKeys.STAGE_DOWNLOAD) {
                parseSucceededDownload(workInfo, currentDownloads)
            } else {
                // FINALIZE success (or legacy single-worker) is terminal
                parseSucceeded(workInfo, currentDownloads)
            }

        private fun parseRunningState(
            workInfo: ObservedDownloadWork,
            workerStage: String?,
            currentDownloads: List<FileProgress>,
        ): DownloadProgressUpdate =
            // Finalizer running means bytes are done, just finalizing registry
            if (workerStage == DownloadWorkKeys.STAGE_FINALIZE) {
                buildFinalizingUpdate(workInfo, currentDownloads)
            } else {
                parseRunning(workInfo, currentDownloads)
            }

        private fun parseCancelled(workInfo: ObservedDownloadWork): DownloadProgressUpdate? {
            val workSessionId = workInfo.outputData.getString(DownloadWorkKeys.KEY_SESSION_ID)
            return if (sessionManager.isSessionStale(workSessionId)) {
                logger.warning(TAG, "Ignoring stale CANCELLED: workSessionId=$workSessionId")
                null
            } else {
                DownloadProgressUpdate(status = DownloadStatus.PAUSED)
            }
        }

        /**
         * SUCCEEDED download worker is intermediate - not terminal in a two-worker chain.
         * Return null so the UI waits for the finalizer to complete.
         */
        private fun parseSucceededDownload(
            workInfo: ObservedDownloadWork,
            currentDownloads: List<FileProgress>,
        ): DownloadProgressUpdate? {
            val workSessionId = workInfo.outputData.getString(DownloadWorkKeys.KEY_SESSION_ID)
            if (sessionManager.isSessionStale(workSessionId)) {
                logger.warning(TAG, "Ignoring stale SUCCEEDED download worker: sessionId=$workSessionId")
                return null
            }
            // Download worker succeeded but finalizer hasn't run yet.
            // Preserve current progress but don't emit READY.
            logger.debug(TAG, "Download worker SUCCEEDED (intermediate) – waiting for finalizer, sessionId=$workSessionId")
            return buildFinalizingUpdate(
                workInfo = workInfo,
                currentDownloads = currentDownloads,
            )
        }

        private fun buildFinalizingUpdate(
            workInfo: ObservedDownloadWork,
            currentDownloads: List<FileProgress>,
        ): DownloadProgressUpdate {
            val postProcessProgress = readPostProcessProgress(workInfo)
            return DownloadProgressUpdate(
                status = DownloadStatus.FINALIZING,
                overallProgress = postProcessProgress ?: 1.0f,
                modelsComplete = currentDownloads.size,
                modelsTotal = currentDownloads.size,
                currentDownloads =
                    currentDownloads.map { file ->
                        if (requiresPostProcessing(file) && file.status != FileStatus.FAILED) {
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

        private fun readPostProcessProgress(workInfo: ObservedDownloadWork): Float? {
            val progress = workInfo.progress
            return postProcessProgressFraction(
                totalBytes = progress.getLong(DownloadKey.POST_PROCESS_TOTAL.key, 0L),
                extractedBytes = progress.getLong(DownloadKey.POST_PROCESS_BYTES.key, 0L),
            )
        }

        private fun requiresPostProcessing(file: FileProgress): Boolean = file.filename.endsWith(".zip", ignoreCase = true)

        private fun firstFailedFile(files: List<FileProgress>): FileProgress? =
            files.firstOrNull { it.status == FileStatus.FAILED }

        private fun failedDownloadMessage(file: FileProgress): String = "Failed to download ${file.filename}"

        private fun parseRunning(
            workInfo: ObservedDownloadWork,
            currentDownloads: List<FileProgress>,
        ): DownloadProgressUpdate {
            val progress = workInfo.progress
            val overallProgress = progress.getFloat(DownloadKey.OVERALL_PROGRESS.key, 0f)
            val modelsComplete = progress.getInt(DownloadKey.MODELS_COMPLETE.key, 0)
            val modelsTotal = progress.getInt(DownloadKey.MODELS_TOTAL.key, currentDownloads.size)
            val speedMBs = progress.getDouble(DownloadKey.SPEED_MBPS.key, 0.0)
            val etaSeconds = progress.getLong(DownloadKey.ETA_SECONDS.key, -1L)

            val filesData = progress.getStringArray(DownloadKey.FILES_PROGRESS.key)

            // If FILES_PROGRESS key is not set at all, pass null for currentDownloads
            // so applyProgressUpdate preserves the existing list via null-coalescing.
            // Only pass a list when the worker has explicitly set file progress data.
            if (filesData == null) {
                return runningUpdateWithoutFiles(
                    overallProgress = overallProgress,
                    modelsComplete = modelsComplete,
                    modelsTotal = modelsTotal,
                    etaSeconds = etaSeconds,
                    speedMBs = speedMBs,
                    currentDownloads = currentDownloads,
                )
            }

            val fileProgressList =
                parseFilesWithRoles(filesData = filesData, currentDownloads = currentDownloads)

            return buildRunningUpdate(
                overallProgress = overallProgress,
                modelsComplete = modelsComplete,
                modelsTotal = modelsTotal,
                downloads = fileProgressList,
                etaSeconds = etaSeconds,
                speedMBs = speedMBs,
                failedFile = firstFailedFile(fileProgressList),
            )
        }

        private fun runningUpdateWithoutFiles(
            overallProgress: Float,
            modelsComplete: Int,
            modelsTotal: Int,
            etaSeconds: Long,
            speedMBs: Double,
            currentDownloads: List<FileProgress>,
        ): DownloadProgressUpdate {
            // A retry attempt may report aggregate progress before per-file data
            // while the preserved list still carries a FAILED file. Stay in
            // ERROR so the Retry action does not flicker away between attempts
            // (ENC-835); otherwise pass null for currentDownloads so
            // applyProgressUpdate preserves the existing list.
            val failedFile = firstFailedFile(currentDownloads)
            return buildRunningUpdate(
                overallProgress = overallProgress,
                modelsComplete = modelsComplete,
                modelsTotal = modelsTotal,
                downloads = if (failedFile != null) currentDownloads else null,
                etaSeconds = etaSeconds,
                speedMBs = speedMBs,
                failedFile = failedFile,
            )
        }

        private fun buildRunningUpdate(
            overallProgress: Float,
            modelsComplete: Int,
            modelsTotal: Int,
            downloads: List<FileProgress>?,
            etaSeconds: Long,
            speedMBs: Double,
            failedFile: FileProgress?,
        ): DownloadProgressUpdate =
            DownloadProgressUpdate(
                status = if (failedFile != null) DownloadStatus.ERROR else DownloadStatus.DOWNLOADING,
                overallProgress = overallProgress,
                modelsComplete = modelsComplete,
                modelsTotal = modelsTotal,
                currentDownloads = downloads,
                estimatedTimeRemaining = etaStringOrNull(etaSeconds),
                currentSpeedMBs = speedMBs.takeIf { it > 0 },
                waitingForUnmeteredNetwork = false,
                errorMessage = failedFile?.let { failedDownloadMessage(it) },
            )

        private fun etaStringOrNull(etaSeconds: Long): String? = if (etaSeconds > 0) formatEta(etaSeconds) else null

        private fun parseFilesWithRoles(
            filesData: Array<String>,
            currentDownloads: List<FileProgress>,
        ): List<FileProgress> {
            val parsedFiles =
                filesData.mapNotNull { file ->
                    parseFileProgress(file).also { parsed ->
                        if (parsed == null) logger.warning(TAG, "Failed to parse file progress: $file")
                    }
                }
            return parsedFiles
                .map { parsed -> withExistingRoles(parsed = parsed, currentDownloads = currentDownloads) }
                .sortedBy { it.filename }
        }

        private fun withExistingRoles(
            parsed: FileProgress,
            currentDownloads: List<FileProgress>,
        ): FileProgress {
            // Match by SHA256 to preserve role mapping (ModelTypes) from the orchestrator
            val existing =
                currentDownloads.firstOrNull { download ->
                    download.sha256 == parsed.sha256
                }
            return if (existing != null) {
                parsed.copy(modelTypes = existing.modelTypes)
            } else {
                logger.warning(TAG, "No existing FileProgress found for SHA256: ${parsed.sha256}. UI roles may be missing.")
                parsed
            }
        }

        private fun parseSucceeded(
            workInfo: ObservedDownloadWork,
            currentDownloads: List<FileProgress>,
        ): DownloadProgressUpdate? {
            val workSessionId = workInfo.outputData.getString(DownloadWorkKeys.KEY_SESSION_ID)

            if (sessionManager.isSessionStale(workSessionId)) {
                logger.warning(TAG, "Ignoring stale SUCCEEDED: workSessionId=$workSessionId")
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

        private fun parseFailed(
            workInfo: ObservedDownloadWork,
            currentDownloads: List<FileProgress>,
        ): DownloadProgressUpdate? {
            val workSessionId = workInfo.outputData.getString(DownloadWorkKeys.KEY_SESSION_ID)

            // Ignore failures from old/stale sessions - these are from previous app runs
            if (sessionManager.isSessionStale(workSessionId)) {
                logger.warning(TAG, "Ignoring stale FAILED: workSessionId=$workSessionId")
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

        fun parseFileProgress(data: String): FileProgress? {
            val parts = data.split("|")
            // Check for at least 6 parts (0-5 indices) since we need sha256 at index 5
            if (parts.size < 6) {
                logger.warning(TAG, "[PARSE_ERROR] parseFileProgress: Not enough parts (need 6, got ${parts.size}): $data")
                return null
            }

            return try {
                val filename = unescapeProgressField(parts[0])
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
                logger.warning(TAG, "Failed to parse file progress: $data", e)
                null
            }
        }

        /**
         * Returns WIFI_BLOCKED when the downloader has been ENQUEUED with an UNMETERED constraint
         * for longer than the debounce threshold, indicating the network constraint is genuinely unmet.
         * Returns CHECKING within the debounce window to avoid false positives during cold-start.
         */
        private fun parseEnqueued(
            workInfo: ObservedDownloadWork,
            workerStage: String?,
            currentDownloads: List<FileProgress>,
        ): DownloadProgressUpdate {
            // WorkManager re-enqueues the work during retry backoff. While a file
            // is FAILED the UI must stay in ERROR (Retry visible); flipping to
            // CHECKING/WIFI_BLOCKED here made the Retry action vanish between
            // attempts even though nothing had resolved (ENC-835).
            val failedFile = firstFailedFile(currentDownloads)
            if (failedFile != null) {
                return DownloadProgressUpdate(
                    status = DownloadStatus.ERROR,
                    currentDownloads = currentDownloads,
                    errorMessage = failedDownloadMessage(failedFile),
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

        private fun unescapeProgressField(value: String): String = value.replace("%7C", "|")
    }
