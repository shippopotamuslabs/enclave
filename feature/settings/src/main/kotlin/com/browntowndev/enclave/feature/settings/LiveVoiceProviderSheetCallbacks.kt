package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi

data class LiveVoiceProviderSheetCallbacks(
    val onDismiss: () -> Unit,
    val onNavigateToLiveVoiceConfigure: () -> Unit,
    val onStartCreateLiveVoiceProviderAsset: () -> Unit,
    val onSelectLiveVoiceProviderAsset: (LiveVoiceProviderAssetUi?) -> Unit,
    val onDeleteLiveVoiceProviderAsset: (String) -> Unit,
)
