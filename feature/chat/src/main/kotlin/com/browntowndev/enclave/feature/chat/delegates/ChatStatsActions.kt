package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.usecase.chat.ChatSessionFlows
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.feature.chat.ChatInputDeps
import com.browntowndev.enclave.feature.chat.ChatSessionDeps
import kotlinx.coroutines.CoroutineScope

/**
 * Response/chat stats sheet actions for
 * [com.browntowndev.enclave.feature.chat.ChatViewModel] (ENC-1395). Sheet state
 * lives in [ChatTelemetryCoordinator]; this class holds the in-memory
 * telemetry row glue.
 */
class ChatStatsActions(
    private val sessionDeps: ChatSessionDeps,
    private val inputDeps: ChatInputDeps,
    private val scope: CoroutineScope,
    private val sessionFlows: ChatSessionFlows,
    private val initialChatIdProvider: () -> ChatId?,
) {
    private val chatTelemetryCoordinator: ChatTelemetryCoordinator
        get() = sessionDeps.chatTelemetryCoordinator

    private val inferenceOrchestrator: InferenceOrchestrator
        get() = inputDeps.inferenceOrchestrator

    fun onResponseStatsClick(messageId: MessageId) {
        val snapshot = sessionFlows.snapshotStates.value.snapshot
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
            scope = scope,
        )
    }

    fun onChatStatsClick() {
        val chatId = inferenceOrchestrator.currentChatId.value ?: initialChatIdProvider() ?: return
        val snapshot = sessionFlows.snapshotStates.value.snapshot
        val inMemoryRows =
            snapshot
                ?.messages
                ?.values
                ?.flatMap { it.telemetryRows }
                .orEmpty()
        chatTelemetryCoordinator.onChatStatsClick(
            chatId = chatId,
            inMemoryTelemetryRows = inMemoryRows,
            scope = scope,
        )
    }

    fun dismissResponseStatsSheet() = chatTelemetryCoordinator.dismissResponseStats()

    fun dismissChatStatsSheet() = chatTelemetryCoordinator.dismissChatStats()
}
