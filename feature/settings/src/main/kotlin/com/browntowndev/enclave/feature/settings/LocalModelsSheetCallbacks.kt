package com.browntowndev.enclave.feature.settings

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
data class LocalModelsSheetCallbacks(
    val onDismiss: () -> Unit,
    val onNavigateToLocalModelConfigure: () -> Unit,
    val onSelectLocalModelAsset: (LocalModelAssetUi?) -> Unit,
    val onSelectLocalModelConfig: (LocalModelConfigUi?) -> Unit,
    val onDeleteLocalModelAsset: (String) -> Unit,
    val onDeleteLocalModelConfig: (String) -> Unit,
    val onConfirmDeletionWithReassignment: (ReassignmentIds) -> Unit,
    val onDismissDeletionSafety: () -> Unit,
    val onDeleteModelPack: (String) -> Unit,
)
