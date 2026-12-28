package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Outbound port for on-device conversation session management.
 *
 * This is the application-layer concept behind the native conversation
 * lifecycle: resolving (and lazily creating) the active [OnDeviceConversationPort]
 * for a model, keeping its history in sync, and owning generation-request
 * accounting. The LiteRT-backed realization lives in infrastructure
 * (`ConversationManagerImpl` in `:core:infrastructure:inference`); callers
 * outside that module depend only on this port.
 */
interface ConversationManagerPort {
    /**
     * Returns the active conversation, initializing it if needed.
     * Thread-safe: concurrent calls will return the same conversation instance.
     *
     * @param modelType The type of model to get the configuration for.
     * @param options Per-request generation options (e.g., sampler overrides).
     * @return The active [OnDeviceConversationPort] instance
     */
    suspend fun getConversation(
        modelType: ModelType,
        options: GenerationOptions? = null,
        onLoadingStarted: suspend () -> Unit = {},
    ): OnDeviceConversationPort

    /**
     * Closes the current conversation and releases resources.
     * After calling this, a new conversation will be created on next getConversation call.
     */
    suspend fun closeConversation()

    /**
     * Sets the historical messages for the conversation.
     * These will be injected as a preface when the conversation is initialized or updated.
     *
     * @param messages The list of historical messages.
     */
    suspend fun setHistory(messages: List<ChatMessage>)

    /**
     * Snapshot of conversation context for local telemetry estimation.
     * History excludes the active user/assistant pair; the current prompt is passed separately.
     */
    fun telemetryContext(): ConversationTelemetryContext

    /**
     * Closes the underlying engine and releases all resources.
     * After calling this, the manager should not be used.
     */
    suspend fun closeEngine()

    /**
     * Begins a new generation request and returns an ownership token. Each send flow
     * must call this once; [endGenerationRequest] in `finally` only affects state when the
     * token still matches the active request.
     */
    fun beginGenerationRequest(): Int

    /**
     * Ends a generation request started by [beginGenerationRequest]. Cancellation is applied
     * only when [requestId] still owns the active request.
     */
    fun endGenerationRequest(requestId: Int)

    /**
     * True while cancellation is latched for the in-flight generation request.
     * A user stop latches it via [cancelProcess] or [cancelCurrentGeneration];
     * the owning [endGenerationRequest] also latches it when a generation
     * completes. A steer's own cancel on the conversation port does not latch
     * this. The latch clears when a new request begins or a conversation is
     * prepared via [getConversation].
     */
    fun isCurrentGenerationCancelled(): Boolean

    /**
     * Monotonic counter bumped only by [cancelProcess]. Unlike the latch it
     * survives the clear in [getConversation] preparation, so a snapshot taken
     * inside one generation can detect a user stop that landed afterwards.
     */
    val currentCancellationEpoch: Int

    /**
     * Cancels the current ongoing generation.
     * This signals the underlying tool executor to abort any ongoing or pending tool calls
     * to safely interrupt the native engine.
     */
    fun cancelCurrentGeneration()

    /**
     * Cancels the active conversation's generation process.
     * This signals the native engine to stop producing tokens immediately,
     * causing the active send flow to terminate with a CancellationException.
     */
    fun cancelProcess()
}
