package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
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

fun ChatViewModel.onModelOverrideSelected(
    selection: com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
) {
    val sheetAssets = modelOverrideSheetAssetsStateFlow().value
    when (selection) {
        is com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection.Local -> {
            val localId = selection.id
            val displayName =
                sheetAssets.localAssets
                    .flatMap { it.configurations }
                    .firstOrNull { it.id == localId }
                    ?.displayName
                    ?: sheetAssets.localAssets
                        .firstOrNull { asset -> asset.configurations.any { it.id == localId } }
                        ?.friendlyName
                    ?: "Local model"
            chatInputCoordinator.onModelOverrideSelected(
                ChatModelOverride.Local(
                    configId =
                        com.browntowndev.enclave.domain.model.config
                            .LocalModelConfigurationId(localId),
                    displayName = displayName,
                ),
            )
        }
        is com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection.Api -> {
            val apiId = selection.id
            val displayName =
                sheetAssets.apiAssets
                    .flatMap { it.configurations }
                    .firstOrNull { it.id == apiId }
                    ?.let { it.displayName.ifBlank { it.modelId } }
                    ?: sheetAssets.apiAssets
                        .firstOrNull { asset -> asset.configurations.any { it.id == apiId } }
                        ?.displayName
                    ?: "API model"
            chatInputCoordinator.onModelOverrideSelected(
                ChatModelOverride.Api(
                    configId =
                        com.browntowndev.enclave.domain.model.config
                            .ApiModelConfigurationId(apiId),
                    displayName = displayName,
                ),
            )
        }
        is com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection.Provided -> {
            applyProvidedOverride(sheetAssets, selection.modelId)
        }
        else -> Unit
    }
    mutableModelOverrideSheetVisibleFlow().value = false
}

private fun ChatViewModel.applyProvidedOverride(
    sheetAssets: ModelOverrideSheetAssets,
    providedModelId: String,
) {
    val displayName =
        sheetAssets.providedAssets
            .firstOrNull { it.modelId == providedModelId }
            ?.displayName
            ?: providedModelId
    chatInputCoordinator.onModelOverrideSelected(
        ChatModelOverride.Provided(
            configId =
                com.browntowndev.enclave.domain.model.config
                    .ProvidedModelConfigurationId(providedModelId),
            displayName = displayName,
        ),
    )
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
