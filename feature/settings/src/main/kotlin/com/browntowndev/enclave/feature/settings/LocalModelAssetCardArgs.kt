package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi

internal data class LocalModelAssetCardArgs(
    val asset: LocalModelAssetUi,
    val reDownloadProgress: ReDownloadProgressUi?,
    val showPresets: Boolean,
    val isSwipeable: Boolean,
    val onSelectAsset: (LocalModelAssetUi) -> Unit,
    val onRequestDeleteAsset: ((LocalModelAssetUi) -> Unit)?,
    val onReDownloadClick: () -> Unit,
)
