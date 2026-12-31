package com.browntowndev.enclave.feature.studio.coordinators

import com.browntowndev.enclave.feature.studio.MultimodalActionCoordinators
import kotlinx.coroutines.CoroutineScope

/**
 * Media and album actions for MultimodalViewModel: model-picker
 * confirm/cancel, media share/animate/delete, and album selection.
 */
class StudioMediaAlbumActions(
    private val actionCoordinators: MultimodalActionCoordinators,
    private val albumSelectionCoordinator: StudioAlbumSelectionCoordinator,
    private val scope: CoroutineScope,
) {
    private val mediaActionsCoordinator: StudioMediaActionsCoordinator
        get() = actionCoordinators.mediaActionsCoordinator
    private val overrideCoordinator: StudioModelOverrideCoordinator
        get() = actionCoordinators.overrideCoordinator

    fun onConfirmModelSelection() {
        overrideCoordinator.confirmSelection()
    }

    fun onCancelModelPicker() {
        overrideCoordinator.cancelPicker()
    }

    fun shareMedia(assetIds: Set<String>) {
        mediaActionsCoordinator.shareMedia(assetIds)
    }

    fun shareSingleMedia(assetId: String) {
        mediaActionsCoordinator.shareSingleMedia(assetId)
    }

    fun onAnimateMedia(
        assetId: String,
        autoAnimate: Boolean = false,
        customPrompt: String? = null,
    ) {
        mediaActionsCoordinator.onAnimateMedia(
            prompt = actionCoordinators.promptCoordinator,
            assetId = assetId,
            autoAnimate = autoAnimate,
            customPrompt = customPrompt,
        )
    }

    fun deleteMedia(id: String) {
        mediaActionsCoordinator.deleteMedia(id)
    }

    fun onToggleSaveBottomSheet() {
        albumSelectionCoordinator.onToggleSaveBottomSheet()
    }

    fun onAddAlbum(name: String) {
        albumSelectionCoordinator.onAddAlbum(scope, name)
    }

    fun toggleMediaSelection(id: String) {
        albumSelectionCoordinator.toggleMediaSelection(id)
    }
}
