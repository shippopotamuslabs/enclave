package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult

internal object ProviderFinishReasonMapper {
    fun fromOpenAiChat(
        finishReason: String,
        text: String,
    ): AgentModelTurnResult = textOnlyTurn(text, finishReason.toOpenAiChatReason())

    fun fromOpenAiResponses(
        status: String,
        incompleteReason: String?,
        responseId: String,
        text: String,
    ): AgentModelTurnResult = textOnlyTurn(text, status.toOpenAiResponsesReason(incompleteReason, responseId))

    fun fromAnthropic(
        stopReason: String,
        text: String,
    ): AgentModelTurnResult = textOnlyTurn(text, stopReason.toAnthropicReason())

    fun fromGoogle(
        finishReason: String,
        text: String,
    ): AgentModelTurnResult = textOnlyTurn(text, finishReason.toGoogleReason())

    fun fromOpenAiChatStream(
        finishReason: String,
        text: String,
    ): AgentModelTurnResult = fromOpenAiChat(finishReason = finishReason, text = text)

    /**
     * Provided proxy (OpenAI-chat-shaped SSE) finish mapping (ENC-1148):
     * any collected tool calls win as [AgentFinishReason.ToolUse]; otherwise
     * null/blank/`stop` is [AgentFinishReason.Stop] and the remaining wire
     * reasons (`length`, `content_filter`, unknown) reuse the OpenAI-chat
     * mapping so the two OpenAI-shaped mappings cannot drift.
     */
    fun fromProvided(
        finishReason: String?,
        hasToolCalls: Boolean,
    ): AgentFinishReason =
        when {
            hasToolCalls -> AgentFinishReason.ToolUse
            finishReason.isNullOrBlank() || finishReason.equals("stop", ignoreCase = true) ->
                AgentFinishReason.Stop
            else -> finishReason.toOpenAiChatReason()
        }

    private fun textOnlyTurn(
        text: String,
        finishReason: AgentFinishReason,
    ): AgentModelTurnResult =
        AgentModelTurnResult(
            assistantText = text,
            toolCalls = emptyList(),
            finishReason = finishReason,
        )

    private fun String.toOpenAiChatReason(): AgentFinishReason =
        when (lowercase()) {
            "stop" -> AgentFinishReason.Stop
            "length" -> AgentFinishReason.MaxTokens
            "content_filter" -> AgentFinishReason.Other("content_filter")
            else -> AgentFinishReason.Other(this)
        }

    private fun String.toOpenAiResponsesReason(
        incompleteReason: String?,
        responseId: String,
    ): AgentFinishReason =
        when (lowercase()) {
            "completed" -> AgentFinishReason.Stop
            "incomplete" ->
                when (incompleteReason?.lowercase()) {
                    "max_output_tokens" -> AgentFinishReason.MaxTokens
                    "content_filter" -> AgentFinishReason.Other("content_filter")
                    null -> AgentFinishReason.Other("incomplete:$responseId")
                    else -> AgentFinishReason.Other(incompleteReason)
                }
            "cancelled", "failed" -> AgentFinishReason.Other(this)
            "paused", "pause_turn" -> AgentFinishReason.Other("pause_turn")
            else -> AgentFinishReason.Other(this)
        }

    private fun String.toAnthropicReason(): AgentFinishReason =
        when (lowercase()) {
            "end_turn", "stop_sequence" -> AgentFinishReason.Stop
            "max_tokens" -> AgentFinishReason.MaxTokens
            else -> AgentFinishReason.Other(this)
        }

    private fun String.toGoogleReason(): AgentFinishReason =
        when (uppercase()) {
            "STOP" -> AgentFinishReason.Stop
            "MAX_TOKENS" -> AgentFinishReason.MaxTokens
            else -> AgentFinishReason.Other(this)
        }
}
