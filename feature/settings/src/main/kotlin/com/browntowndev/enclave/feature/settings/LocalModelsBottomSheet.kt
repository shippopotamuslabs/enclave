package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi

/**
 * Pure bottom sheet (ENC-891): re-download state and actions arrive as
 * state + callbacks from `SettingsRoute`, which owns the
 * [ModelReDownloadViewModel] binding.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongParameterList")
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
    reDownloadStates: Map<String, ReDownloadProgressUi> = emptyMap(),
    packReDownloadStates: Map<String, ReDownloadProgressUi> = emptyMap(),
    onReDownloadModel: (String) -> Unit = {},
    onDownloadModelPack: (String) -> Unit = {},
) {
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
        onReDownloadModel = onReDownloadModel,
        onDownloadModelPack = onDownloadModelPack,
        onDeleteModelPack = onDeleteModelPack,
        packReDownloadStates = packReDownloadStates,
    )
}
