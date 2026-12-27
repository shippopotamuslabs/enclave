package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.Flow

/**
 * Port interface for executing the Council pipeline (multi-model inference pipeline).
 * This abstracts the WorkManager implementation from the domain layer.
 */
interface PipelineExecutorPort {
    /**
     * Executes the Council pipeline for generating a chat response.
     * @param chatId Unique identifier for the chat session
     * @param userMessage The user's input text
     * @return Flow of MessageGenerationState for UI updates
     */
    // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    fun executePipeline(
        chatId: String,
        userMessage: String,
        userMessageId: MessageId? = null,
        assistantMessageId: MessageId? = null,
        toolingEnabled: Boolean = false,
        seatOverrides: Map<ModelType, ChatModelOverride> = emptyMap(),
    ): Flow<MessageGenerationState>

    /**
     * Stops the current inference pipeline.
     * This is a best-effort operation and may not stop immediately.
     *
     * @param pipelineId The unique identifier of the pipeline to stop
     */
    suspend fun stopPipeline(pipelineId: String)
}
