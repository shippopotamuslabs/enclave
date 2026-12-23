package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.inference.GenerationEvent
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.LlamaModelConfig
import kotlinx.coroutines.flow.Flow

/**
 * Engine contract for llama.cpp operations.
 * Provides a clean Kotlin interface over the JNI layer.
 */
// ENC-943 (TooManyFunctions, 11 functions): Port contract: the method set is the interface surface.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
interface LlamaEnginePort {
    /**
     * Initialize the engine with the given model configuration.
     * Must be called before any other operations.
     */
    suspend fun initialize(config: LlamaModelConfig)

    /**
     * Start a new conversation with an optional system prompt.
     * Clears any previous conversation history.
     */
    suspend fun startConversation(systemPrompt: String? = null)

    /**
     * Append a message to the conversation history.
     */
    suspend fun appendMessage(message: ChatMessage)

    /**
     * Replace the entire conversation history with the given messages.
     * Clears existing history and sets up new messages starting with system prompt.
     *
     * @param messages List of messages to set as history (excluding system prompt)
     */
    suspend fun setHistory(messages: List<ChatMessage>)

    /**
     * Start text generation based on conversation history.
     * Returns a flow of GenerationEvent for streaming tokens.
     */
    fun generate(): Flow<GenerationEvent>

    /**
     * Start text generation with per-request GenerationOptions.
     * Derives reasoning budget, penalties, and timeout from options rather than config defaults.
     *
     * @param options Per-request generation options
     */
    fun generateWithOptions(
        options: GenerationOptions,
        continuation: Boolean = false,
        prevMessageCount: Int = 0,
    ): Flow<GenerationEvent>

    /**
     * Stop the current generation if in progress.
     */
    suspend fun stopGeneration()

    /**
     * Reset the conversation, optionally with a new system prompt.
     */
    suspend fun resetConversation(systemPrompt: String? = null)

    /**
     * Unload the model and release all resources.
     */
    suspend fun unload()

    /**
     * Check if a model is currently loaded.
     */
    fun isLoaded(): Boolean

    /**
     * Returns the total KV cache token count accumulated across all prior turns.
     * For KV-fixed sessions this gives the true full-context size as seen by the model.
     */
    suspend fun contextUsage(): Int
}
