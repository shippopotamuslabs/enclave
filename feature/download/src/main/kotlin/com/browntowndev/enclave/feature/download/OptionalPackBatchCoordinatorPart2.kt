package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.domain.model.download.DownloadBatchTarget
import com.browntowndev.enclave.domain.model.download.DownloadScreenPlanner
import com.browntowndev.enclave.domain.model.download.DownloadState
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.OptionalDownloadPack
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.OptionalPackDownloadStatus
import com.browntowndev.enclave.feature.download.OptionalPackBatchCoordinator.OptionalPackRuntimeState
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun OptionalPackBatchCoordinator.buildOptionalPackUiModels(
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

internal fun OptionalPackBatchCoordinator.applyOptionalBatchState(
    pack: OptionalDownloadPack,
    state: DownloadState,
) {
    val packFiles = state.currentDownloads.filter { it.sha256.lowercase() in pack.fileShas }
    val hasFailedFile =
        state.status == DownloadStatus.ERROR || packFiles.any { it.status == FileStatus.FAILED }
    if (hasFailedFile) {
        val failureMessage = state.errorMessage ?: "Download failed"
        updateOptionalRuntime(pack.packId) {
            copy(
                status = OptionalPackDownloadStatus.FAILED,
                speedMBs = null,
                errorMessage = failureMessage,
            )
        }
        _activeBatch.value = null
        launchNextQueuedOptionalPack()
        return
    }
    when (state.status) {
        DownloadStatus.READY -> {
            updateOptionalRuntime(pack.packId) {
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
            _activeBatch.value = null
            launchNextQueuedOptionalPack()
        }
        DownloadStatus.FINALIZING -> {
            val extractProgress = state.postProcessProgress ?: state.overallProgress
            updateOptionalRuntime(pack.packId) {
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

internal fun OptionalPackBatchCoordinator.applyDownloadingOptionalBatchState(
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
    updateOptionalRuntime(pack.packId) {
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

internal fun OptionalPackBatchCoordinator.enqueueOptionalPack(packId: String) {
    if (_activeBatch.value == DownloadBatchTarget.Optional(packId)) {
        return
    }
    if (packId !in pendingOptionalQueue) {
        pendingOptionalQueue.addLast(packId)
    }
    updateOptionalRuntime(packId) {
        copy(
            status = OptionalPackDownloadStatus.QUEUED,
            speedMBs = null,
            errorMessage = null,
        )
    }
}

internal fun OptionalPackBatchCoordinator.launchNextQueuedOptionalPack() {
    scope.launch {
        startNextQueuedLoop()
    }
}

internal suspend fun OptionalPackBatchCoordinator.startNextQueuedLoop() {
    if (_activeBatch.value != null) return
    val nextId = pendingOptionalQueue.removeFirstOrNull() ?: return
    val pack = screenPlan.optionalPacks.firstOrNull { it.packId == nextId } ?: return
    startOptionalPackBatchLoop(pack)
}

internal suspend fun OptionalPackBatchCoordinator.startOptionalPackBatchLoop(initialPack: OptionalDownloadPack) {
    var currentPack: OptionalDownloadPack? = initialPack
    while (currentPack != null) {
        val pack = currentPack
        updateOptionalRuntime(pack.packId) {
            copy(
                status = OptionalPackDownloadStatus.DOWNLOADING,
                bytesDownloaded = 0L,
                totalBytes = pack.totalBytes,
                progress = 0f,
                speedMBs = null,
                postProcessProgress = null,
                errorMessage = null,
            )
        }
        // Set active target before starting orchestrator work so all emissions attribute to this pack.
        _activeBatch.value = DownloadBatchTarget.Optional(pack.packId)
        val packSlice = DownloadScreenPlanner.sliceForAssets(modelsResult, pack.assets)
        val started = onStartBatch(packSlice)
        if (started) {
            onObserveWorkProgress()
            return
        }
        updateOptionalRuntime(pack.packId) {
            copy(
                status = OptionalPackDownloadStatus.FAILED,
                speedMBs = null,
                errorMessage = "Download failed",
            )
        }
        if (_activeBatch.value == DownloadBatchTarget.Optional(pack.packId)) {
            _activeBatch.value = null
        }
        val nextId = pendingOptionalQueue.removeFirstOrNull()
        currentPack = nextId?.let { id -> screenPlan.optionalPacks.firstOrNull { it.packId == id } }
    }
}

internal fun OptionalPackBatchCoordinator.updateOptionalRuntime(
    packId: String,
    transform: OptionalPackRuntimeState.() -> OptionalPackRuntimeState,
) {
    _optionalRuntimeStates.update { states ->
        val current = states[packId] ?: OptionalPackRuntimeState()
        states + (packId to current.transform())
    }
}
