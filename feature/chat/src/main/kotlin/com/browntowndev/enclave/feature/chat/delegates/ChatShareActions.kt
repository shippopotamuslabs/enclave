package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.feature.chat.ChatInputDeps
import com.browntowndev.enclave.feature.chat.ChatSessionDeps
import kotlinx.coroutines.CoroutineScope

/**
 * Share and shared-chat import actions for
 * [com.browntowndev.enclave.feature.chat.ChatViewModel] (ENC-1395). State lives in
 * [ChatShareCoordinator]; this class holds the chat-id fallback glue.
 */
class ChatShareActions(
    private val sessionDeps: ChatSessionDeps,
    private val inputDeps: ChatInputDeps,
    private val scope: CoroutineScope,
    private val initialChatIdProvider: () -> ChatId?,
) {
    private val chatShareCoordinator: ChatShareCoordinator
        get() = sessionDeps.chatShareCoordinator

    private val inferenceOrchestrator: InferenceOrchestrator
        get() = inputDeps.inferenceOrchestrator

    fun onShareClick(messageId: MessageId) {
        chatShareCoordinator.onShareClick(
            messageId = messageId,
            chatId = inferenceOrchestrator.currentChatId.value ?: initialChatIdProvider(),
        )
    }

    fun onShareTurn() {
        chatShareCoordinator.onShareTurn(
            scope = scope,
            chatId = inferenceOrchestrator.currentChatId.value ?: initialChatIdProvider(),
        )
    }

    fun onShareFullChat() {
        chatShareCoordinator.onShareFullChat(
            scope = scope,
            chatId = inferenceOrchestrator.currentChatId.value ?: initialChatIdProvider(),
        )
    }

    fun onDismissShareSheet() = chatShareCoordinator.onDismissShareSheet()

    fun onLoadSharedChat(shareId: String) {
        chatShareCoordinator.onLoadSharedChat(scope, shareId)
    }

    fun onConfirmSharedChatImport() {
        chatShareCoordinator.onConfirmSharedChatImport(scope)
    }

    fun onCancelSharedChatImport() {
        chatShareCoordinator.onCancelSharedChatImport()
    }
}
