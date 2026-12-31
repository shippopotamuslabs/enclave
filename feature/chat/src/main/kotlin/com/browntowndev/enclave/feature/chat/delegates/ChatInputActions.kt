package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.feature.chat.chatCoroutineExceptionHandler
import com.browntowndev.enclave.feature.chat.ChatCoreDeps
import com.browntowndev.enclave.feature.chat.ChatInputDeps
import com.browntowndev.enclave.feature.chat.ChatModeMapper
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.ChatOperationNames
import com.browntowndev.enclave.feature.chat.ChatToolDeps
import com.browntowndev.enclave.feature.chat.ChatUiDeps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Composer input, mode, and attachment actions for [com.browntowndev.enclave.feature.chat.ChatViewModel]
 * (ENC-1395). Owns no state of its own: text, mode, and attachment state live
 * in [ChatInputCoordinator] and [SpeechInputCoordinator]; this class holds
 * the input-event glue (dictation sync, mode persistence, attachment policy).
 */
class ChatInputActions(
    private val coreDeps: ChatCoreDeps,
    private val inputDeps: ChatInputDeps,
    private val uiDeps: ChatUiDeps,
    private val toolDeps: ChatToolDeps,
    private val scope: CoroutineScope,
) {
    private val chatInputCoordinator: ChatInputCoordinator
        get() = inputDeps.chatInputCoordinator

    private val speechInputCoordinator: SpeechInputCoordinator
        get() = inputDeps.speechInputCoordinator

    private val photoAttachmentPolicyResolver = uiDeps.photoAttachmentPolicyResolver

    private val errorHandler = toolDeps.errorHandler

    private val setSelectedChatMode = coreDeps.setSelectedChatMode

    fun onInputChange(inputText: String) {
        speechInputCoordinator.onInputChanged(inputText)
        chatInputCoordinator.onInputChange(inputText)
    }

    /** ENC-1157: revert a dictation cleanup back to the raw transcript in one tap. */
    fun onUndoDictationCleanup() {
        speechInputCoordinator.undoCleanup()?.let { rawText ->
            chatInputCoordinator.onInputChange(rawText)
        }
    }

    fun onEditMessage(message: String) {
        speechInputCoordinator.onInputChanged(message)
        chatInputCoordinator.onInputChange(message)
    }

    fun onModeChange(mode: ChatModeUi) {
        chatInputCoordinator.onModeChange(mode)
        scope.launch(
            errorHandler.chatCoroutineExceptionHandler(
                "chat.attachment.policy",
                "Failed to evaluate attachment policy",
                "Could not update the selected mode.",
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
            scope.launch {
                setSelectedChatMode(ChatModeMapper.run { mode.toDomain() })
            }
        }
    }

    fun onImagesSelected(uris: List<String>) {
        scope.launch(
            errorHandler.chatCoroutineExceptionHandler(
                ChatOperationNames.IMAGE_PREPARE,
                "Failed to prepare images",
                "Could not attach the selected images. Please try again.",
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
                scope = scope,
                maxItems = policy.maxItems,
                append = true,
            )
        }
    }

    fun removeImage(uri: String) = chatInputCoordinator.removeImage(uri)

    fun clearSelectedImages() = chatInputCoordinator.clearSelectedImages()

    fun onFileSelected(uri: String?) = chatInputCoordinator.onFileSelected(uri, scope)

    fun clearSelectedFile() = chatInputCoordinator.clearSelectedFile()
}
