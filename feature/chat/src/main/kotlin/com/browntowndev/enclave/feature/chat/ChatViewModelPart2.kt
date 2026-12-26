package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import kotlinx.coroutines.launch

/**
 * Input and mode events split out of [ChatViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 */

fun ChatViewModel.onInputChange(inputText: String) {
    speechInputCoordinator.onInputChanged(inputText)
    chatInputCoordinator.onInputChange(inputText)
}

/** ENC-1157: revert a dictation cleanup back to the raw transcript in one tap. */
fun ChatViewModel.onUndoDictationCleanup() {
    speechInputCoordinator.undoCleanup()?.let { rawText ->
        chatInputCoordinator.onInputChange(rawText)
    }
}

fun ChatViewModel.onEditMessage(message: String) {
    speechInputCoordinator.onInputChanged(message)
    chatInputCoordinator.onInputChange(message)
}

fun ChatViewModel.onModeChange(mode: ChatModeUi) {
    chatInputCoordinator.onModeChange(mode)
    vmScope.launch(
        errorHandler.coroutineExceptionHandler(
            "chat.attachment.policy",
            "Failed to evaluate attachment policy",
            "Could not update the selected mode.",
            classification = FailureClassification.EXPECTED,
        ),
    ) {
        val policy =
            photoAttachmentPolicyResolver.resolve(
                mode,
                chatInputCoordinator.selectedModelOverride.value,
            )
        if (!policy.isEnabled) {
            chatInputCoordinator.clearSelectedImages()
        } else if (chatInputCoordinator.selectedImageUris.value.size > policy.maxItems) {
            chatInputCoordinator.trimSelectedImages(policy.maxItems)
        }
    }
    if (mode != ChatModeUi.OTHER) {
        vmScope.launch {
            setSelectedChatMode(ChatModeMapper.run { mode.toDomain() })
        }
    }
}

fun ChatViewModel.onModelOverrideSelected(selection: AssignmentSelection) {
    // Shared mapping with the council seat picker (ENC-623 R1): display-name
    // resolution lives in selectionToOverride (ChatViewModelPart11).
    selectionToOverride(selection)?.let { override ->
        chatInputCoordinator.onModelOverrideSelected(override)
        chatInputCoordinator.stageSwapDefaultPrompt(override)
    }
    mutableModelOverrideSheetVisibleFlow().value = false
}

/**
 * Inverse of [selectionToOverride] for preseeding the model override picker
 * (ENC-1142). Matches each override kind against the same visible asset
 * identity the picker lists render by; stale/missing ids yield null.
 */
internal fun ChatModelOverride?.toAssignmentSelection(
    sheetAssets: ModelOverrideSheetAssets,
): AssignmentSelection? =
    when (this) {
        is ChatModelOverride.Local ->
            configId.value
                .takeIf { id -> sheetAssets.localAssets.any { asset -> asset.configurations.any { it.id == id } } }
                ?.let(AssignmentSelection::Local)
        is ChatModelOverride.Api ->
            configId.value
                .takeIf { id -> sheetAssets.apiAssets.any { asset -> asset.configurations.any { it.id == id } } }
                ?.let(AssignmentSelection::Api)
        is ChatModelOverride.Provided ->
            configId.value
                .takeIf { id -> sheetAssets.providedAssets.any { it.modelId == id } }
                ?.let(AssignmentSelection::Provided)
        null -> null
    }

fun ChatViewModel.onImagesSelected(uris: List<String>) {
    vmScope.launch(
        errorHandler.coroutineExceptionHandler(
            ChatOperationNames.IMAGE_PREPARE,
            "Failed to prepare images",
            "Could not attach the selected images. Please try again.",
            classification = FailureClassification.EXPECTED,
        ),
    ) {
        val policy =
            photoAttachmentPolicyResolver.resolve(
                chatInputCoordinator.selectedMode.value,
                chatInputCoordinator.selectedModelOverride.value,
            )
        if (!policy.isEnabled) {
            chatInputCoordinator.clearSelectedImages()
            return@launch
        }
        chatInputCoordinator.onImagesSelected(
            uris = uris,
            scope = vmScope,
            maxItems = policy.maxItems,
            append = true,
        )
    }
}

fun ChatViewModel.removeImage(uri: String) = chatInputCoordinator.removeImage(uri)

fun ChatViewModel.clearSelectedImages() = chatInputCoordinator.clearSelectedImages()

fun ChatViewModel.onFileSelected(uri: String?) = chatInputCoordinator.onFileSelected(uri, vmScope)
