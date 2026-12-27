package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.FileAttachment
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ModelType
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
    // Signal only (ENC-1194 slice E): the owning session persists the
    // final content itself. The indicator fallback above keeps key
    // resolution working during the DB-lag window.
    inferenceOrchestrator.stopInference(
        scope = vmScope,
        activeTurnKey = activeTurnKey,
    )
    toolExecutionBannerCoordinator.clearBanner()
}

fun ChatViewModel.onNavigationChatIdChanged(chatId: ChatId?) {
    val previousChatId = inferenceOrchestrator.currentChatId.value
    inferenceOrchestrator.syncActiveChatFromNavigation(chatId)
    // Seat overrides belong to one chat (ENC-623 R1): clear them (with the
    // pending picker/prompt state) only when navigation actually changes the
    // chat. Null navigation is a no-op in the orchestrator and clears nothing;
    // re-selecting the same chat keeps the picks.
    if (chatId != null && previousChatId != chatId) {
        chatInputCoordinator.clearCouncilSeatOverrides()
        chatInputCoordinator.clearPendingSwapDefault()
        // ENC-1073: notices belong to the chat that raised them.
        mutableNoticeQueueFlow().value = emptyList()
    }
}

fun ChatViewModel.createNewChat() {
    onStopTts()
    liveVoiceCoordinator.cancel()
    speechInputCoordinator.stopListening()
    activeTurnKeyFlow.value?.let { key ->
        // By message (ENC-1194 chomp): a council seat's snapshot lives
        // under the primary key, so clearing the seat key is a no-op.
        vmScope.launch { clearActiveChatTurnSnapshot.clearForMessage(key) }
    }
    inferenceOrchestrator.createNewChat()
    // ENC-1073: a new chat must not inherit the previous chat's notices.
    mutableNoticeQueueFlow().value = emptyList()
    chatInputCoordinator.clearInput()
    chatInputCoordinator.clearModelOverride()
    chatInputCoordinator.clearCouncilSeatOverrides()
    chatInputCoordinator.clearPendingSwapDefault()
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

/** Hide the inline error card while keeping the message's failed status and Retry affordance. */
fun ChatViewModel.dismissChatNoticeCard(noticeId: Long) {
    mutableNoticeQueueFlow().value = ChatNoticeQueue.dismissCard(noticeQueue, noticeId)
}

/** Drop one queued notice completely (after navigating to Settings, picking another model, or retrying). */
fun ChatViewModel.dismissChatNotice(noticeId: Long) {
    mutableNoticeQueueFlow().value = ChatNoticeQueue.remove(noticeQueue, noticeId)
}

/**
 * ENC-1073: resend the failed user text through the normal send path.
 * The send path appends a fresh user bubble, same as a manual resend.
 */
fun ChatViewModel.retryChatNotice(noticeId: Long) {
    val notice = noticeQueue.firstOrNull { it.id == noticeId } ?: return
    dismissChatNotice(noticeId)
    val retryText = notice.retryText
    // Never clobber an in-progress draft, staged attachments, or a running
    // generation: the notice dismisses and nothing sends (ENC-1073).
    val canRetry =
        !uiState.value.isGenerating &&
            chatInputCoordinator.inputText.value.isBlank() &&
            chatInputCoordinator.selectedImageUris.value.isEmpty() &&
            chatInputCoordinator.selectedFileText.value == null &&
            chatInputCoordinator.selectedFileName.value == null
    if (retryText == null || !canRetry) return
    chatInputCoordinator.onInputChange(retryText)
    onSendMessage()
}

internal fun ChatViewModel.councilSeatOverridesBySlot():
    Map<ModelType, ChatModelOverride> =
    chatInputCoordinator.councilSeatOverrides.value.mapKeys { (seat, _) -> seat.toModelType() }

private fun ChatUiState.activeTurnKeyFromIndicator(): ActiveChatTurnKey? {
    val chatId = chatId ?: return null
    val messageId = activeIndicatorMessageId ?: return null
    return messageId
        .takeIf { id ->
            messages.any { message -> message.id == id && message.role == MessageRole.Assistant }
        }?.let { id -> ActiveChatTurnKey(ChatId(chatId), MessageId(id)) }
}
