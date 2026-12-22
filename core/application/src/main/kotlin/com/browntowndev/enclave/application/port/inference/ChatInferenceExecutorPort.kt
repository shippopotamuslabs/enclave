package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.Flow

/**
 * Port for single-model chat inference execution.
 * Implementation may run in-process or via a foreground service.
 */
interface ChatInferenceExecutorPort {
    /**
     * Execute single-model inference. Returns Flow of MessageGenerationState.
     * Implementation determines whether to run in a background service based on the flag.
     *
     * @param prompt The user's input text
     * @param userMessageId The ID of the user message being sent
     * @param assistantMessageId The ID of the assistant message to populate
     * @param chatId The chat ID for loading conversation history
     * @param userHasImage Whether an image is attached to the prompt
     * @param modelType The target engine type (FAST or THINKING)
     * @param backgroundInferenceEnabled Whether to use a persistent background service
     * @return Flow of MessageGenerationState for UI updates
     */
    // ENC-943 (LongParameterList, 7 params): Contract surface: parameters are the port/DAO call contract.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    fun execute(
        prompt: String,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        chatId: ChatId,
        userHasImage: Boolean,
        modelType: ModelType,
        backgroundInferenceEnabled: Boolean,
    ): Flow<MessageGenerationState>

    /**
     * Execute single-model inference using an explicit preset override instead of a slot assignment.
     */
    // ENC-943 (LongParameterList, 8 params): Contract surface: parameters are the port/DAO call contract.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    fun executeWithOverride(
        prompt: String,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        chatId: ChatId,
        userHasImage: Boolean,
        modelOverride: ChatModelOverride,
        resolvedConfiguration: ActiveModelConfiguration,
        backgroundInferenceEnabled: Boolean,
    ): Flow<MessageGenerationState>

    /**
     * Stops any running inference associated with this port.
     */
    fun stop()
}
