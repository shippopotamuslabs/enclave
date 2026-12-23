package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi

internal fun showsDownloadIndicator(
    asset: LocalModelAssetUi,
    reDownloadProgress: ReDownloadProgressUi?,
    showPresets: Boolean,
): Boolean = !showPresets || reDownloadProgress != null || asset.isDownloadOnly

internal fun showsDetailsChevron(
    asset: LocalModelAssetUi,
    reDownloadProgress: ReDownloadProgressUi?,
    showPresets: Boolean,
): Boolean = reDownloadProgress == null && showPresets && !asset.isDownloadOnly

internal fun failedDownloadDescription(reDownloadProgress: ReDownloadProgressUi?): String =
    if (reDownloadProgress is ReDownloadProgressUi.Failed) {
        "Download Failed: ${reDownloadProgress.error}"
    } else {
        "Download Failed"
    }

internal fun isLocalModelAssetSwipeable(onRequestDeleteAsset: ((LocalModelAssetUi) -> Unit)?): Boolean = onRequestDeleteAsset != null
