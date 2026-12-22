package com.browntowndev.enclave.feature.studio

import kotlinx.coroutines.launch

/**
 * Media/album actions split out of [MultimodalViewModel] so the class stays under the TooManyFunctions threshold (ENC-943).
 */

fun MultimodalViewModel.onConfirmModelSelection() {
    overrideCoordinator.confirmSelection()
}

fun MultimodalViewModel.onCancelModelPicker() {
    overrideCoordinator.cancelPicker()
}

fun MultimodalViewModel.shareMedia(assetIds: Set<String>) {
    mediaActionsCoordinator.shareMedia(assetIds)
}

fun MultimodalViewModel.shareSingleMedia(assetId: String) {
    mediaActionsCoordinator.shareSingleMedia(assetId)
}

fun MultimodalViewModel.onAnimateMedia(
    assetId: String,
    autoAnimate: Boolean = false,
    customPrompt: String? = null,
) {
    mediaActionsCoordinator.onAnimateMedia(
        prompt = promptCoordinator,
        assetId = assetId,
        autoAnimate = autoAnimate,
        customPrompt = customPrompt,
    )
}

fun MultimodalViewModel.deleteMedia(id: String) {
    mediaActionsCoordinator.deleteMedia(id)
}

fun MultimodalViewModel.onToggleSaveBottomSheet() {
    albumSelectionCoordinator.onToggleSaveBottomSheet()
}

fun MultimodalViewModel.onAddAlbum(name: String) {
    albumSelectionCoordinator.onAddAlbum(vmScope, name)
}

fun MultimodalViewModel.toggleMediaSelection(id: String) {
    albumSelectionCoordinator.toggleMediaSelection(id)
}
