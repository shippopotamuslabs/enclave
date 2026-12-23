package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.MessageId

/**
 * Share and stats events split out of [ChatViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 */

fun ChatViewModel.onShareClick(messageId: MessageId) {
    chatShareCoordinator.onShareClick(
        messageId = messageId,
        chatId = inferenceOrchestrator.currentChatId.value ?: initialChatId,
    )
}

fun ChatViewModel.onShareTurn() {
    chatShareCoordinator.onShareTurn(
        scope = vmScope,
        chatId = inferenceOrchestrator.currentChatId.value ?: initialChatId,
    )
}

fun ChatViewModel.onShareFullChat() {
    chatShareCoordinator.onShareFullChat(
        scope = vmScope,
        chatId = inferenceOrchestrator.currentChatId.value ?: initialChatId,
    )
}

fun ChatViewModel.onDismissShareSheet() = chatShareCoordinator.onDismissShareSheet()

fun ChatViewModel.onResponseStatsClick(messageId: MessageId) {
    val snapshot = activeTurnSnapshotStateFlow.value.snapshot
    // Only use in-memory telemetry rows that belong to the clicked message. Previously this fell
    // back to every message's rows in the active snapshot when the clicked message had none, which
    // inflated the displayed input total with unrelated rows and then "dropped" once persistence
    // replaced the in-memory data with the correct per-message rows.
    val inMemoryRows =
        snapshot
            ?.messages
            ?.get(messageId)
            ?.telemetryRows
            .orEmpty()
    chatTelemetryCoordinator.onResponseStatsClick(
        messageId = messageId,
        inMemoryTelemetryRows = inMemoryRows,
        scope = vmScope,
    )
}

fun ChatViewModel.onChatStatsClick() {
    val chatId = inferenceOrchestrator.currentChatId.value ?: initialChatId ?: return
    val snapshot = activeTurnSnapshotStateFlow.value.snapshot
    val inMemoryRows =
        snapshot
            ?.messages
            ?.values
            ?.flatMap { it.telemetryRows }
            .orEmpty()
    chatTelemetryCoordinator.onChatStatsClick(
        chatId = chatId,
        inMemoryTelemetryRows = inMemoryRows,
        scope = vmScope,
    )
}

fun ChatViewModel.onLoadSharedChat(
    shareId: String,
    decryptionKey: String? = null,
) {
    chatShareCoordinator.onLoadSharedChat(vmScope, shareId, decryptionKey)
}

fun ChatViewModel.onConfirmSharedChatImport() {
    chatShareCoordinator.onConfirmSharedChatImport(vmScope)
}

fun ChatViewModel.onCancelSharedChatImport() {
    chatShareCoordinator.onCancelSharedChatImport()
}
