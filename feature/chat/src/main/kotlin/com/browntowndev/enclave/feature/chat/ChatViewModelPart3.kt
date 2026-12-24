package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.FileAttachment
import com.browntowndev.enclave.domain.model.chat.MessageId
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Generation lifecycle events split out of [ChatViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 */

fun ChatViewModel.clearSelectedFile() = chatInputCoordinator.clearSelectedFile()

fun ChatViewModel.stopGeneration() {
    val currentUiState = uiState.value
    if (!currentUiState.isGenerating || !currentUiState.canStop) {
        loggingPort.debug(
            ChatViewModel.TAG,
            "stopGeneration ignored isGenerating=${currentUiState.isGenerating} canStop=${currentUiState.canStop}",
        )
        return
    }
    val activeTurnKey = activeTurnKeyFlow.value ?: currentUiState.activeTurnKeyFromIndicator()
    val finalContent =
        activeTurnKey
            ?.let { key ->
                activeTurnSnapshotStateFlow.value.snapshot
                    ?.messages
                    ?.get(key.assistantMessageId)
            }?.content
    inferenceOrchestrator.stopInference(
        scope = vmScope,
        activeTurnKey = activeTurnKey,
        finalContent = finalContent,
    )
    toolExecutionBannerCoordinator.clearBanner()
}

fun ChatViewModel.onNavigationChatIdChanged(chatId: ChatId?) {
    inferenceOrchestrator.syncActiveChatFromNavigation(chatId)
}

fun ChatViewModel.createNewChat() {
    onStopTts()
    liveVoiceCoordinator.cancel()
    speechInputCoordinator.stopListening()
    activeTurnKeyFlow.value?.let { key ->
        vmScope.launch {
            clearActiveChatTurnSnapshot(key)
            inferenceOrchestrator.acknowledgeTurn(key)
        }
    }
    inferenceOrchestrator.createNewChat()
    chatInputCoordinator.clearInput()
    chatInputCoordinator.clearModelOverride()
    chatInputCoordinator.clearCouncilSeatOverrides()
    mutableModelOverrideSheetVisibleFlow().value = false
    vmScope.launch(start = CoroutineStart.UNDISPATCHED) {
        val persistedMode = getSelectedChatMode().first()
        chatInputCoordinator.onModeChange(ChatModeMapper.run { persistedMode.toUi() })
    }
    toolExecutionBannerCoordinator.clearBanner()
}

fun ChatViewModel.onSendMessage() {
    val input = chatInputCoordinator.inputText.value
    val fileText = chatInputCoordinator.selectedFileText.value
    val fileName = chatInputCoordinator.selectedFileName.value

    vmScope.launch(
        errorHandler.coroutineExceptionHandler(
            "chat.message.send",
            "Failed to send message",
            "Could not send message. Please try again.",
            classification = FailureClassification.EXPECTED,
        ),
    ) {
        if (!hasConfiguredChatModelFlow.first() && chatInputCoordinator.selectedModelOverride.value == null) {
            return@launch
        }
        val selectedImageUris =
            if (
                photoAttachmentPolicyResolver
                    .resolve(
                        chatInputCoordinator.selectedMode.value,
                        chatInputCoordinator.selectedModelOverride.value,
                    ).isEnabled
            ) {
                chatInputCoordinator.selectedImageUris.value
            } else {
                emptyList()
            }
        val fileAttachments =
            if (fileText != null && fileName != null) {
                listOf(FileAttachment(name = fileName, content = fileText))
            } else {
                emptyList()
            }
        val responseMode =
            ChatResponseModeMapper.fromSelection(
                chatInputCoordinator.selectedMode.value,
                chatInputCoordinator.selectedModelOverride.value,
                seatOverrides = councilSeatOverridesBySlot(),
            )
        inferenceOrchestrator.sendMessage(
            scope = vmScope,
            input = input,
            responseMode = responseMode,
            selectedImageUris = selectedImageUris,
            fileAttachments = fileAttachments,
            initialChatId = initialChatId,
            onInputCleared = {
                speechInputCoordinator.clearUndoState()
                chatInputCoordinator.clearInput()
            },
        )
    }
}

private fun ChatUiState.activeTurnKeyFromIndicator(): ActiveChatTurnKey? {
    val chatId = chatId ?: return null
    val messageId = activeIndicatorMessageId ?: return null
    return messageId
        .takeIf { id ->
            messages.any { message -> message.id == id && message.role == MessageRole.Assistant }
        }?.let { id -> ActiveChatTurnKey(ChatId(chatId), MessageId(id)) }
}
