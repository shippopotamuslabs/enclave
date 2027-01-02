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
     * Normalized gateway finish mapping (ENC-1504): collected tool calls
     * win as [AgentFinishReason.ToolUse]; otherwise the boundary reasons
     * map directly (`stop`/`max_tokens`/`other`, null treated as stop).
     */
    fun fromGateway(
        finishReason: String?,
        hasToolCalls: Boolean,
    ): AgentFinishReason =
        when {
            hasToolCalls || finishReason == "tool_use" -> AgentFinishReason.ToolUse
            finishReason.isNullOrBlank() || finishReason == "stop" -> AgentFinishReason.Stop
            finishReason == "max_tokens" -> AgentFinishReason.MaxTokens
            else -> AgentFinishReason.Other(finishReason)
        }
}
