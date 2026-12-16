package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalModelsBottomSheet(
    uiState: SettingsUiState,
    onDismiss: () -> Unit,
    onNavigateToLocalModelConfigure: () -> Unit,
    onSelectLocalModelAsset: (LocalModelAssetUi?) -> Unit,
    onSelectLocalModelConfig: (LocalModelConfigUi?) -> Unit,
    onDeleteLocalModelAsset: (String) -> Unit,
    onDeleteLocalModelConfig: (String) -> Unit,
    onConfirmDeletionWithReassignment: (String?, String?, String?) -> Unit,
    onDismissDeletionSafety: () -> Unit,
    onDeleteModelPack: (String) -> Unit,
    reDownloadViewModel: ModelReDownloadViewModel = hiltViewModel(),
) {
    val reDownloadUiState by reDownloadViewModel.uiState.collectAsStateWithLifecycle()
    val reDownloadStates = reDownloadUiState.modelStates
    val packReDownloadStates = reDownloadUiState.packStates

    LocalModelsBottomSheetContent(
        uiState = uiState,
        reDownloadStates = reDownloadStates,
        onDismiss = onDismiss,
        onNavigateToLocalModelConfigure = onNavigateToLocalModelConfigure,
        onSelectLocalModelAsset = onSelectLocalModelAsset,
        onSelectLocalModelConfig = onSelectLocalModelConfig,
        onDeleteLocalModelAsset = onDeleteLocalModelAsset,
        onDeleteLocalModelConfig = onDeleteLocalModelConfig,
        onConfirmDeletionWithReassignment = onConfirmDeletionWithReassignment,
        onDismissDeletionSafety = onDismissDeletionSafety,
        onReDownloadModel = { modelId -> reDownloadViewModel.reDownloadModel(modelId) },
        onDownloadModelPack = { packId -> reDownloadViewModel.reDownloadPack(packId) },
        onDeleteModelPack = onDeleteModelPack,
        packReDownloadStates = packReDownloadStates,
    )
}
