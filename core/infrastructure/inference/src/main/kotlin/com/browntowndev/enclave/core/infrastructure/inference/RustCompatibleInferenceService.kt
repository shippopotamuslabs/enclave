package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.LlmInferencePort

/**
 * Extended inference service contract for providers that support the Rust agent loop.
 * Implementations complete a single model turn given the full session context managed by Rust.
 */
interface RustCompatibleInferenceService : LlmInferencePort {
    val baseUrl: String?
        get() = null

    /** Configured or last-resolved model slug for this service (ENC-1320). */
    val resolvedModelId: String?
        get() = null

    /**
     * Sanitized provider host/base URL for inference telemetry, or `"local"`
     * for on-device services (ENC-1320). Never contains credentials or query params.
     */
    val telemetryProvider: String?
        get() = null

    /**
     * Complete one model turn. The Rust engine manages history and compaction; this method
     * is called once per turn with the full session context it assembled.
     *
     * @param sessionMessages full message history from the Rust session (already compacted if needed)
     * @param systemPrompt system prompt to prepend (may differ from [options] if Rust overrides it)
     * @param availableTools per-turn callable tools from the Rust session (not [GenerationOptions.activeTools]);
     *   typically derived from the turn catalog plus any tools activated via disclosure this session
     * @param options original [GenerationOptions] from [sendPrompt] (catalog, IDs, model params, etc.)
     * @param allowToolCall whether the model is permitted to emit a tool call this turn
     * @param onTextToken callback for each streamed text delta
     * @param onThinkingToken callback for each streamed reasoning/thinking delta
     * @param onLifecycleEvent optional hook for non-token lifecycle events (e.g. engine load)
     */
    // ENC-943 (LongParameterList, 9 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    suspend fun completeSingleTurn(
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        contextSidecars: String? = null,
        availableTools: List<ToolDefinition>,
        allowToolCall: Boolean,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
        options: GenerationOptions,
        onLifecycleEvent: suspend (InferenceEvent) -> Unit = {},
    ): AgentModelTurnResult
}
