package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun LocalModelsSheetRoute(
    uiState: SettingsUiState,
    callbacks: LocalModelsSheetCallbacks,
    reDownloadViewModel: ModelReDownloadViewModel = hiltViewModel(),
) {
    val reDownloadUiState by reDownloadViewModel.uiState.collectAsStateWithLifecycle()

    LocalModelsBottomSheetContent(
        uiState = uiState,
        reDownloadStates = reDownloadUiState.modelStates,
        onDismiss = callbacks.onDismiss,
        onNavigateToLocalModelConfigure = callbacks.onNavigateToLocalModelConfigure,
        onSelectLocalModelAsset = callbacks.onSelectLocalModelAsset,
        onSelectLocalModelConfig = callbacks.onSelectLocalModelConfig,
        onDeleteLocalModelAsset = callbacks.onDeleteLocalModelAsset,
        onDeleteLocalModelConfig = callbacks.onDeleteLocalModelConfig,
        onConfirmDeletionWithReassignment = callbacks.onConfirmDeletionWithReassignment,
        onDismissDeletionSafety = callbacks.onDismissDeletionSafety,
        onReDownloadModel = reDownloadViewModel::reDownloadModel,
        onDownloadModelPack = reDownloadViewModel::reDownloadPack,
        onDeleteModelPack = callbacks.onDeleteModelPack,
        packReDownloadStates = reDownloadUiState.packStates,
    )
}
