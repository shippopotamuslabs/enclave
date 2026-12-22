package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.infrastructure.inference.telemetry.PromptCacheDiagnosticsContext
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.PromptCacheSidecarDiagnostics
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import com.openai.models.chat.completions.ChatCompletionMessageParam

/**
 * Prompt-cache diagnostics sink for OpenAI-SDK turns (ENC-915 slice 1).
 *
 * The real implementation owns the per-chat diagnostics state and emits the
 * `PROMPT_CACHE*` debug lines; [NoopPromptCacheDiagnosticsPort] discards every
 * turn. Implementations must not swallow failures: an exception thrown here
 * propagates to the turn caller exactly as the previous direct call did.
 *
 * This port stays in the inference module, beside the other turn-collaborator
 * contracts, because [Turn] carries OpenAI SDK message types and internal
 * telemetry types that `:core:application` intentionally does not depend on.
 */
interface PromptCacheDiagnosticsPort {

    /** Per-turn inputs for [logPromptCacheDiagnostics]; the scalars travel together from the single call site. */
    data class Turn(
        val sequenceIndex: Int,
        val inputTokens: Int?,
        val cacheReadInputTokens: Int?,
        val messages: List<ChatCompletionMessageParam>,
        val allowToolCall: Boolean,
        val toolCalls: List<AgentRawToolCall>,
        val appendOnlyClears: Int,
        val appendOnlyLastClearReason: String?,
        val diagnosticsContext: PromptCacheDiagnosticsContext,
        val wireJsonBody: String,
        val sidecarCapture: PromptCacheSidecarDiagnostics.SidecarWireCapture,
    )

    fun logPromptCacheDiagnostics(turn: Turn)

    /** Drops all retained per-chat diagnostics state. */
    fun clear()
}

/** No-op diagnostics: turns are accepted and discarded, with no state retained. */
internal object NoopPromptCacheDiagnosticsPort : PromptCacheDiagnosticsPort {
    override fun logPromptCacheDiagnostics(turn: PromptCacheDiagnosticsPort.Turn) = Unit

    override fun clear() = Unit
}
