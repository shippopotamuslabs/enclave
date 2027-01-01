package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi

data class MediaProviderSheetCallbacks(
    val onDismiss: () -> Unit,
    val onNavigateToMediaConfigure: () -> Unit,
    val onStartCreateMediaProviderAsset: () -> Unit,
    val onSelectMediaProviderAsset: (MediaProviderAssetUi?) -> Unit,
    val onDeleteMediaProviderAsset: (String) -> Unit,
)
