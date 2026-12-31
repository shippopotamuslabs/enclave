package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.download.DownloadWorkLifecycle
import com.browntowndev.enclave.domain.model.download.DownloadWorkSnapshot

internal fun isFailedWork(workInfo: DownloadWorkSnapshot): Boolean =
    workInfo.isTerminalFailure || workInfo.lifecycle == DownloadWorkLifecycle.CANCELLED

internal fun isQueuedWork(workInfo: DownloadWorkSnapshot): Boolean =
    workInfo.lifecycle == DownloadWorkLifecycle.ENQUEUED ||
        workInfo.lifecycle == DownloadWorkLifecycle.BLOCKED

internal fun failedProgress(): ReDownloadProgressUi.Failed = ReDownloadProgressUi.Failed("Download failed")

internal fun withModelState(
    state: ReDownloadUiState,
    modelId: String,
    progress: ReDownloadProgressUi?,
): ReDownloadUiState =
    if (progress == null) {
        state.copy(modelStates = state.modelStates - modelId)
    } else {
        state.copy(modelStates = state.modelStates + (modelId to progress))
    }

internal fun withPackState(
    state: ReDownloadUiState,
    packId: String,
    progress: ReDownloadProgressUi?,
): ReDownloadUiState =
    if (progress == null) {
        state.copy(packStates = state.packStates - packId)
    } else {
        state.copy(packStates = state.packStates + (packId to progress))
    }
