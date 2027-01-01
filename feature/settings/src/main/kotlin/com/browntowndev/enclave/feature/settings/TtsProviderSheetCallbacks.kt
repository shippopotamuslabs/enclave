package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi

data class TtsProviderSheetCallbacks(
    val onDismiss: () -> Unit,
    val onNavigateToTtsConfigure: () -> Unit,
    val onStartCreateTtsProviderAsset: () -> Unit,
    val onSelectTtsProviderAsset: (TtsProviderAssetUi?) -> Unit,
    val onDeleteTtsProviderAsset: (String) -> Unit,
)
