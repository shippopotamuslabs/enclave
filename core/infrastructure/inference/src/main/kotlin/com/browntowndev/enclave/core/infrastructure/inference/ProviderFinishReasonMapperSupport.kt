package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult

internal fun textOnlyTurn(
    text: String,
    finishReason: AgentFinishReason,
): AgentModelTurnResult =
    AgentModelTurnResult(
        assistantText = text,
        toolCalls = emptyList(),
        finishReason = finishReason,
    )

internal fun String.toOpenAiChatReason(): AgentFinishReason =
    when (lowercase()) {
        "stop" -> AgentFinishReason.Stop
        "length" -> AgentFinishReason.MaxTokens
        "content_filter" -> AgentFinishReason.Other("content_filter")
        else -> AgentFinishReason.Other(this)
    }

internal fun String.toOpenAiResponsesReason(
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

internal fun String.toAnthropicReason(): AgentFinishReason =
    when (lowercase()) {
        "end_turn", "stop_sequence" -> AgentFinishReason.Stop
        "max_tokens" -> AgentFinishReason.MaxTokens
        else -> AgentFinishReason.Other(this)
    }

internal fun String.toGoogleReason(): AgentFinishReason =
    when (uppercase()) {
        "STOP" -> AgentFinishReason.Stop
        "MAX_TOKENS" -> AgentFinishReason.MaxTokens
        else -> AgentFinishReason.Other(this)
    }
