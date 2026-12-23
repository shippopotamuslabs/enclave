package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopToolCallFormat
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import com.browntowndev.enclave.domain.model.inference.AgentSummaryResult
import com.browntowndev.enclave.domain.model.inference.AgentToolResult

internal fun AgentModelTurnResult.toFfi(loggingPort: LoggingPort? = null): FfiModelResponse =
    FfiModelResponse(
        assistantText = FfiPayloadGuard.capAssistantText(assistantText, loggingPort),
        toolCalls = toolCalls.map { it.toFfi(loggingPort) },
        finishReason = finishReason.toFfi(),
        providerReasoningContent = providerReasoningContent,
    )

internal fun AgentRawToolCall.toFfi(loggingPort: LoggingPort? = null): FfiRawToolCall =
    FfiRawToolCall(
        id = id,
        name = name,
        argumentsJson = FfiPayloadGuard.capToolArgs(argumentsJson, name, loggingPort),
    )

internal fun AgentFinishReason.toFfi(): FfiFinishReason =
    when (this) {
        AgentFinishReason.ToolUse -> FfiFinishReason.ToolUse
        AgentFinishReason.Stop -> FfiFinishReason.Stop
        AgentFinishReason.MaxTokens -> FfiFinishReason.MaxTokens
        is AgentFinishReason.Other -> FfiFinishReason.Other(reason)
    }

internal fun AgentToolResult.toFfi(): FfiToolResultRecord =
    FfiToolResultRecord(
        callId = callId,
        resultJson = resultJson,
        truncated = truncated,
        softFailure = softFailure,
        activatedToolNames = activatedToolNames,
    )

internal fun AgentSummaryResult.toFfi(): FfiSummaryResult =
    FfiSummaryResult(
        summaryText = summaryText,
        lastMessageId = lastMessageId,
    )

internal fun AgentLoopToolCallFormat.toFfi(): FfiToolCallFormat =
    when (this) {
        AgentLoopToolCallFormat.STRUCTURED -> FfiToolCallFormat.STRUCTURED
        AgentLoopToolCallFormat.DSML -> FfiToolCallFormat.DSML
        AgentLoopToolCallFormat.CDATA -> FfiToolCallFormat.CDATA
        AgentLoopToolCallFormat.BRACKET_ARRAY -> FfiToolCallFormat.BRACKET_ARRAY
        AgentLoopToolCallFormat.XML_TOOL_CALL -> FfiToolCallFormat.XML_TOOL_CALL
        AgentLoopToolCallFormat.RAW_JSON -> FfiToolCallFormat.RAW_JSON
        AgentLoopToolCallFormat.CALL_BRACE -> FfiToolCallFormat.CALL_BRACE
    }
