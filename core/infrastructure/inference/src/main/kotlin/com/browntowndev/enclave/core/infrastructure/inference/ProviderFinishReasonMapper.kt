package com.browntowndev.enclave.core.infrastructure.inference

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
}
