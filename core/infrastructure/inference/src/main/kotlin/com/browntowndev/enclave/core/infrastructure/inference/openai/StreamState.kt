package com.browntowndev.enclave.core.infrastructure.inference.openai

import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.openai.models.responses.Response

/**
 * Tracks the mutable accumulator for an OpenAI Responses API streaming session.
 *
 * Maintains StringBuilder fields for efficient string concatenation across hundreds
 * of delta events. These mutable builders are mutated in place rather than via copy()
 * since they are only accessed sequentially in the streaming loop.
 */
data class StreamState(
    var emittedAny: Boolean = false,
    var receivedTerminalEvent: Boolean = false,
    var outputTextDeltaCount: Int = 0,
    var reasoningTextDeltaCount: Int = 0,
    var reasoningSummaryDeltaCount: Int = 0,
    var refusalTextDeltaCount: Int = 0,
    val toolCallRequests: MutableList<ToolCallRequest> = mutableListOf(),
    var responseId: String? = null,
    val providerToolCallIds: MutableList<String> = mutableListOf(),
    val providerToolItemIds: MutableList<String> = mutableListOf(),
    val outputTextByPart: MutableMap<String, StringBuilder> = mutableMapOf(),
    val reasoningTextByPart: MutableMap<String, StringBuilder> = mutableMapOf(),
    val reasoningSummaryByPart: MutableMap<String, StringBuilder> = mutableMapOf(),
    val refusalTextByPart: MutableMap<String, StringBuilder> = mutableMapOf(),
    val streamedAssistantMessage: StringBuilder = StringBuilder(),
    val capturedFunctionCallByKey: MutableMap<String, CapturedFunctionCall> = mutableMapOf(),
) {
    private val usageAccumulator = OpenAiStreamUsageAccumulator()

    val inputTokens: Int? get() = usageAccumulator.inputTokens
    val outputTokens: Int? get() = usageAccumulator.outputTokens
    val reasoningTokens: Int? get() = usageAccumulator.reasoningTokens
    val cacheReadInputTokens: Int? get() = usageAccumulator.cacheReadInputTokens
    val cacheWriteInputTokens: Int? get() = usageAccumulator.cacheWriteInputTokens
    val costUsd: java.math.BigDecimal? get() = usageAccumulator.costUsd

    fun applyResponseUsage(response: Response) {
        accumulateResponseStreamUsage(response, usageAccumulator)
    }
}

/**
 * Captured function-call metadata from output_item_added and output_item_done events.
 */
data class CapturedFunctionCall(
    val itemId: String,
    val callId: String,
    val toolName: String,
    val argumentsJson: String,
)

/**
 * Result of an OpenAI Responses API streaming session, returned to callers
 * of [OpenAiResponseStreamHandler.toStreamedResponse].
 *
 * [functionCalls] contains all function calls detected during the stream,
 * preserving order for parallel tool calls. [functionCall] returns the first
 * (or only) call for backward compatibility with single-call usage.
 */
data class StreamedOpenAiResponse(
    val emittedAny: Boolean,
    val functionCalls: List<ToolCallRequest>,
    val responseId: String?,
    val providerToolCallIds: List<String>,
    val providerToolItemIds: List<String>,
    val assistantMessageText: String,
    val finishReason: String? = null,
    val providerReasoningContent: String? = null,
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val reasoningTokens: Int? = null,
    val cacheReadInputTokens: Int? = null,
    val cacheWriteInputTokens: Int? = null,
    val costUsd: java.math.BigDecimal? = null,
) {
    /** Single-call convenience: the first function call, or null if none. */
    val functionCall: ToolCallRequest? get() = functionCalls.firstOrNull()

    /** Single-call convenience: the first provider tool call ID, or null if none. */
    val providerToolCallId: String? get() = providerToolCallIds.firstOrNull()

    /** Single-call convenience: the first provider tool item ID, or null if none. */
    val providerToolItemId: String? get() = providerToolItemIds.firstOrNull()
}
