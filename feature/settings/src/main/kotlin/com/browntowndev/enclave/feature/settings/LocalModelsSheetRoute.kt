package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi

/**
 * Sheet host for the local-models bottom sheet (ENC-891): invoked at the
 * sheet-open site in `SettingsScreen`, it binds
 * [ModelReDownloadViewModel] (scoped to the settings destination entry,
 * the same owner `SettingsRoute` bound it through before), collects its
 * re-download state, and renders [LocalModelsBottomSheetContent] with the
 * SettingsViewModel callbacks forwarded from the screen.
 */
// ENC-943 (LongParameterList, 11 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun LocalModelsSheetRoute(
    uiState: SettingsUiState,
    onDismiss: () -> Unit,
    onNavigateToLocalModelConfigure: () -> Unit,
    onSelectLocalModelAsset: (LocalModelAssetUi?) -> Unit,
    onSelectLocalModelConfig: (LocalModelConfigUi?) -> Unit,
    onDeleteLocalModelAsset: (String) -> Unit,
    onDeleteLocalModelConfig: (String) -> Unit,
    onConfirmDeletionWithReassignment: (ReassignmentIds) -> Unit,
    onDismissDeletionSafety: () -> Unit,
    onDeleteModelPack: (String) -> Unit,
    reDownloadViewModel: ModelReDownloadViewModel = hiltViewModel(),
) {
    val reDownloadUiState by reDownloadViewModel.uiState.collectAsStateWithLifecycle()

    LocalModelsBottomSheetContent(
        uiState = uiState,
        reDownloadStates = reDownloadUiState.modelStates,
        onDismiss = onDismiss,
        onNavigateToLocalModelConfigure = onNavigateToLocalModelConfigure,
        onSelectLocalModelAsset = onSelectLocalModelAsset,
        onSelectLocalModelConfig = onSelectLocalModelConfig,
        onDeleteLocalModelAsset = onDeleteLocalModelAsset,
        onDeleteLocalModelConfig = onDeleteLocalModelConfig,
        onConfirmDeletionWithReassignment = onConfirmDeletionWithReassignment,
        onDismissDeletionSafety = onDismissDeletionSafety,
        onReDownloadModel = reDownloadViewModel::reDownloadModel,
        onDownloadModelPack = reDownloadViewModel::reDownloadPack,
        onDeleteModelPack = onDeleteModelPack,
        packReDownloadStates = reDownloadUiState.packStates,
    )
}
