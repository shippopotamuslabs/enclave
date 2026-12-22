package com.browntowndev.enclave.application.services.chat

import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.usecase.chat.ChatHistoryRehydrator
import com.browntowndev.enclave.application.usecase.chat.ChatInferenceRequestPreparer
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.util.concurrent.CancellationException

internal class DirectChatTurnDelegate(
    private val inferenceRequestPreparer: ChatInferenceRequestPreparer,
    private val historyRehydrator: ChatHistoryRehydrator,
    private val messageRepository: MessagePort,
) {
    // ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    internal fun generateWithService(
        prompt: String,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        chatId: ChatId,
        service: LlmInferencePort,
        modelType: ModelType,
        explicitConfiguration: ActiveModelConfiguration? = null,
    ): Flow<MessageGenerationState> =
        flow {
            // Load the conversation once per turn and share the snapshot with
            // preparation and rehydration (ENC-641). On failure the consumers
            // fall back to their standalone loads, preserving prior behavior.
            val historySnapshot = loadHistorySnapshot(chatId)
            val preparedRequest =
                inferenceRequestPreparer(
                    prompt = prompt,
                    chatId = chatId,
                    userMessageId = userMessageId,
                    assistantMessageId = assistantMessageId,
                    modelType = modelType,
                    explicitConfiguration = explicitConfiguration,
                    historyMessages = historySnapshot,
                )

            emitPreRetrievalSources(
                sources = preparedRequest.preRetrievalSources,
                modelType = modelType,
            )

            rehydrateOrDegrade(
                chatId = chatId,
                userMessageId = userMessageId,
                assistantMessageId = assistantMessageId,
                service = service,
                historySnapshot = historySnapshot,
            )

            service
                .sendPrompt(
                    preparedRequest.prompt,
                    preparedRequest.options,
                    closeConversation = false,
                ).collect { event ->
                    mapEvent(
                        event = event,
                        modelType = modelType,
                    )?.let { emit(it) }
                }
        }

    /** Loads the turn's conversation once; null on failure so consumers fall back to standalone loads. */
    internal suspend fun loadHistorySnapshot(chatId: ChatId): List<Message>? =
        try {
            messageRepository.getMessagesForChat(chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    /** Rehydrates history into the service; ordinary failures degrade to no-history execution. */
    internal suspend fun rehydrateOrDegrade(
        chatId: ChatId,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        service: LlmInferencePort,
        historySnapshot: List<Message>?,
    ) {
        try {
            historyRehydrator(
                chatId = chatId,
                userMessageId = userMessageId,
                assistantMessageId = assistantMessageId,
                service = service,
                historyMessages = historySnapshot,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Degraded: proceed without rehydrated history (canon section 10;
            // the failure surfaces as the turn's own outcome downstream).
        }
    }
}
