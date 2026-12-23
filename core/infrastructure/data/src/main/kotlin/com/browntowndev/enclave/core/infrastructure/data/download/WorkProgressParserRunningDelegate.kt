package com.browntowndev.enclave.core.infrastructure.data.download
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.DownloadKey
import com.browntowndev.enclave.domain.model.download.DownloadProgressUpdate
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.util.formatEta

internal class WorkProgressParserRunningDelegate(
    private val logger: LoggingPort,
    private val parseFileProgress: (String) -> FileProgress?,
) {
    /** Aggregate progress values read from worker progress data (ENC-936 grouping). */
    internal data class AggregateDownloadProgress(
        val overallProgress: Float,
        val modelsComplete: Int,
        val modelsTotal: Int,
        val etaSeconds: Long,
        val speedMBs: Double,
    )

    fun firstFailedFile(files: List<FileProgress>): FileProgress? =
        files.firstOrNull { it.status == FileStatus.FAILED }

    fun failedDownloadMessage(file: FileProgress): String = "Failed to download ${file.filename}"

    fun parseRunning(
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
        val aggregate =
            AggregateDownloadProgress(
                overallProgress = overallProgress,
                modelsComplete = modelsComplete,
                modelsTotal = modelsTotal,
                etaSeconds = etaSeconds,
                speedMBs = speedMBs,
            )

        // If FILES_PROGRESS key is not set at all, pass null for currentDownloads
        // so applyProgressUpdate preserves the existing list via null-coalescing.
        // Only pass a list when the worker has explicitly set file progress data.
        if (filesData == null) {
            return runningUpdateWithoutFiles(
                aggregate = aggregate,
                currentDownloads = currentDownloads,
            )
        }

        val fileProgressList =
            parseFilesWithRoles(filesData = filesData, currentDownloads = currentDownloads)

        return buildRunningUpdate(
            aggregate = aggregate,
            downloads = fileProgressList,
            failedFile = firstFailedFile(fileProgressList),
        )
    }

    fun runningUpdateWithoutFiles(
        aggregate: AggregateDownloadProgress,
        currentDownloads: List<FileProgress>,
    ): DownloadProgressUpdate {
        // A retry attempt may report aggregate progress before per-file data
        // while the preserved list still carries a FAILED file. Stay in
        // ERROR so the Retry action does not flicker away between attempts
        // (ENC-835); otherwise pass null for currentDownloads so
        // applyProgressUpdate preserves the existing list.
        val failedFile = firstFailedFile(currentDownloads)
        return buildRunningUpdate(
            aggregate = aggregate,
            downloads = if (failedFile != null) currentDownloads else null,
            failedFile = failedFile,
        )
    }

    fun buildRunningUpdate(
        aggregate: AggregateDownloadProgress,
        downloads: List<FileProgress>?,
        failedFile: FileProgress?,
    ): DownloadProgressUpdate =
        DownloadProgressUpdate(
            status = if (failedFile != null) DownloadStatus.ERROR else DownloadStatus.DOWNLOADING,
            overallProgress = aggregate.overallProgress,
            modelsComplete = aggregate.modelsComplete,
            modelsTotal = aggregate.modelsTotal,
            currentDownloads = downloads,
            estimatedTimeRemaining = etaStringOrNull(aggregate.etaSeconds),
            currentSpeedMBs = aggregate.speedMBs.takeIf { it > 0 },
            waitingForUnmeteredNetwork = false,
            errorMessage = failedFile?.let { failedDownloadMessage(it) },
        )

    fun etaStringOrNull(etaSeconds: Long): String? = if (etaSeconds > 0) formatEta(etaSeconds) else null

    fun parseFilesWithRoles(
        filesData: Array<String>,
        currentDownloads: List<FileProgress>,
    ): List<FileProgress> {
        val parsedFiles =
            filesData.mapNotNull { file ->
                parseFileProgress(file).also { parsed ->
                    if (parsed == null) logger.warning(WORK_PROGRESS_PARSER_TAG, "Failed to parse file progress: $file")
                }
            }
        return parsedFiles
            .map { parsed -> withExistingRoles(parsed = parsed, currentDownloads = currentDownloads) }
            .sortedBy { it.filename }
    }

    fun withExistingRoles(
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
            logger.warning(
                WORK_PROGRESS_PARSER_TAG,
                "No existing FileProgress found for SHA256: ${parsed.sha256}. UI roles may be missing.",
            )
            parsed
        }
    }
}
