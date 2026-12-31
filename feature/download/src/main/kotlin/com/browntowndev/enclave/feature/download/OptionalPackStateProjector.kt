package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.domain.model.download.DownloadScreenPlan
import com.browntowndev.enclave.domain.model.download.DownloadState
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.OptionalDownloadPack
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.OptionalPackDownloadStatus

/**
 * Projects orchestrator download state onto optional-pack runtime state
 * for [OptionalPackBatchCoordinator] (ENC-1412), and builds the pack UI
 * models from runtime states, persisted decisions, and session skips.
 * Runtime writes go through the batch queue, which stays the single
 * owner of the runtime-state flow.
 */
internal class OptionalPackStateProjector(
    private val screenPlan: DownloadScreenPlan,
    private val batchQueue: OptionalPackBatchQueue,
) {
    fun buildOptionalPackUiModels(
        runtimeStates: Map<String, OptionalPackRuntimeState>,
        decisions: Map<String, OptionalPackDecision>,
        sessionSkipped: Set<String>,
    ): List<OptionalPackUiModel> =
        screenPlan.optionalPacks.mapNotNull { pack ->
            val persistedDeclined = decisions[pack.packId] == OptionalPackDecision.DECLINED
            if (persistedDeclined || pack.packId in sessionSkipped) {
                return@mapNotNull null
            }
            val runtime = runtimeStates[pack.packId] ?: OptionalPackRuntimeState(totalBytes = pack.totalBytes)
            OptionalPackUiModel(
                packId = pack.packId,
                displayName = pack.displayName,
                totalBytes = runtime.totalBytes.takeIf { it > 0L } ?: pack.totalBytes,
                bytesDownloaded = runtime.bytesDownloaded,
                progress = runtime.progress,
                speedMBs = runtime.speedMBs,
                postProcessProgress = runtime.postProcessProgress,
                status = runtime.status.toUi(),
                errorMessage = runtime.errorMessage,
            )
        }

    fun applyOptionalBatchState(
        pack: OptionalDownloadPack,
        state: DownloadState,
    ) {
        val packFiles = state.currentDownloads.filter { it.sha256.lowercase() in pack.fileShas }
        val hasFailedFile =
            state.status == DownloadStatus.ERROR || packFiles.any { it.status == FileStatus.FAILED }
        if (hasFailedFile) {
            val failureMessage = state.errorMessage ?: "Download failed"
            batchQueue.updateOptionalRuntime(pack.packId) {
                copy(
                    status = OptionalPackDownloadStatus.FAILED,
                    speedMBs = null,
                    errorMessage = failureMessage,
                )
            }
            batchQueue.activeBatchFlow.value = null
            batchQueue.launchNextQueuedOptionalPack()
            return
        }
        when (state.status) {
            DownloadStatus.READY -> {
                batchQueue.updateOptionalRuntime(pack.packId) {
                    copy(
                        status = OptionalPackDownloadStatus.COMPLETE,
                        bytesDownloaded = pack.totalBytes,
                        totalBytes = pack.totalBytes,
                        progress = 1f,
                        speedMBs = null,
                        postProcessProgress = null,
                        errorMessage = null,
                    )
                }
                batchQueue.activeBatchFlow.value = null
                batchQueue.launchNextQueuedOptionalPack()
            }
            DownloadStatus.FINALIZING -> {
                val extractProgress = state.postProcessProgress ?: state.overallProgress
                batchQueue.updateOptionalRuntime(pack.packId) {
                    copy(
                        status = OptionalPackDownloadStatus.FINALIZING,
                        bytesDownloaded = pack.totalBytes,
                        totalBytes = pack.totalBytes,
                        progress = extractProgress.coerceIn(0f, 1f),
                        speedMBs = null,
                        postProcessProgress = state.postProcessProgress,
                        errorMessage = null,
                    )
                }
            }
            DownloadStatus.DOWNLOADING,
            DownloadStatus.WIFI_BLOCKED,
            -> {
                applyDownloadingOptionalBatchState(pack = pack, state = state, packFiles = packFiles)
            }
            else -> Unit
        }
    }

    private fun applyDownloadingOptionalBatchState(
        pack: OptionalDownloadPack,
        state: DownloadState,
        packFiles: List<FileProgress>,
    ) {
        val downloaded = packFiles.sumOf { it.bytesDownloaded }
        val total = packFiles.sumOf { it.totalBytes }.takeIf { it > 0L } ?: pack.totalBytes
        val computedProgress =
            if (total > 0L && packFiles.isNotEmpty()) {
                (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            } else {
                state.overallProgress.coerceIn(0f, 1f)
            }
        batchQueue.updateOptionalRuntime(pack.packId) {
            copy(
                status = OptionalPackDownloadStatus.DOWNLOADING,
                bytesDownloaded = downloaded,
                totalBytes = total,
                progress = computedProgress,
                speedMBs = state.currentSpeedMBs,
                errorMessage = null,
            )
        }
    }
}
