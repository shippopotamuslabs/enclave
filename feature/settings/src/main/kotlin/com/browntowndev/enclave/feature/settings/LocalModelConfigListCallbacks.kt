package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi

internal data class LocalModelConfigListCallbacks(
    val onDismiss: () -> Unit,
    val onBack: () -> Unit,
    val onEditConfig: (LocalModelConfigUi) -> Unit,
    val onRequestDeleteAsset: (LocalModelAssetUi) -> Unit,
    val onRequestDeleteConfig: (LocalModelConfigUi) -> Unit,
    val onAddConfig: () -> Unit,
)
