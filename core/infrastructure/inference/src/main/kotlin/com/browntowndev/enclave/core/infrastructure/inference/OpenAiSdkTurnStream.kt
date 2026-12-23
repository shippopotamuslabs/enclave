package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.core.infrastructure.inference.openai.OpenAiResponseStreamHandler
import com.browntowndev.enclave.core.infrastructure.inference.openai.OpenAiStreamUsageAccumulator
import com.browntowndev.enclave.core.infrastructure.inference.openai.OpenAiWireJsonSerializer
import com.browntowndev.enclave.core.infrastructure.inference.openai.StreamState
import com.browntowndev.enclave.core.infrastructure.inference.openai.StreamedOpenAiResponse
import com.browntowndev.enclave.core.infrastructure.inference.openai.accumulateOpenAiStreamUsage
import com.browntowndev.enclave.core.infrastructure.inference.wire.truncateForLogs as sharedTruncateForLogs
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.fasterxml.jackson.core.type.TypeReference
import com.openai.core.JsonValue
import com.openai.errors.OpenAIServiceException
import com.openai.models.chat.completions.ChatCompletionCreateParams
import com.openai.models.responses.ResponseCreateParams
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runInterruptible
import java.math.BigDecimal
import java.util.Optional

/** Chat Completions and Responses streaming, including tool-call delta assembly. */
internal class OpenAiSdkTurnStream(
    private val host: OpenAiTurnStreamingHost,
) {
    private val client get() = host.client
    private val modelId get() = host.modelId
    private val provider get() = host.provider
    private val modelType get() = host.modelType
    private val baseUrl get() = host.baseUrl
    private val loggingPort get() = host.loggingPort
    private val tag get() = host.tag

    suspend fun streamChatCompletions(
        params: ChatCompletionCreateParams,
        chatId: ChatId? = null,
        userMessageId: MessageId? = null,
        assistantMessageId: MessageId? = null,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ): StreamedOpenAiResponse {
        logChatRequest(params)
        val state = StreamAccumulationState()
        collectChatCompletionStream(params = params, state = state, emitEvent = emitEvent)
        return buildChatStreamResponse(
            state = state,
            params = params,
            chatId = chatId,
            userMessageId = userMessageId,
            assistantMessageId = assistantMessageId,
        )
    }

    private suspend fun collectChatCompletionStream(
        params: ChatCompletionCreateParams,
        state: StreamAccumulationState,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ) {
        try {
            client.chat().completions().createStreaming(params).use { streamResponse ->
                consumeChatEventStream(
                    iterator = streamResponse.stream().iterator(),
                    state = state,
                    emitEvent = emitEvent,
                )
                requireChatStreamFinished(state)
            }
        } catch (e: OpenAIServiceException) {
            val detail = describeException(e)
            throw RuntimeException(detail, e)
        }
    }

    private suspend fun consumeChatEventStream(
        iterator: Iterator<com.openai.models.chat.completions.ChatCompletionChunk>,
        state: StreamAccumulationState,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ) {
        while (currentCoroutineContext().isActive && runInterruptible { iterator.hasNext() }) {
            val event = runInterruptible { iterator.next() }
            val shouldStop = processStreamEvent(event = event, state = state, emitEvent = emitEvent)
            if (shouldStop) break
        }
    }

    private suspend fun requireChatStreamFinished(state: StreamAccumulationState) {
        val truncated = !state.finishedEmitted && currentCoroutineContext().isActive
        if (!truncated) return
        loggingPort.warning(
            tag,
            "Chat stream ended without finishReason model=$modelId " +
                "outputTextDeltas=${state.outputTextDeltaCount} " +
                "reasoningChars=${state.accumulatedReasoning.length} " +
                "toolCallDeltas=${state.trackedToolCalls.size}",
        )
        // Throw for every truncated stream — including reasoning-only (CoT) and
        // mid-tool-call truncation — so the agent loop retries instead of treating
        // a dropped connection as a completed turn. The message must contain
        // "stream ended unexpectedly" so retry classification treats it as transient.
        throw RuntimeException(
            "Model stream ended unexpectedly without finish signal " +
                "(provider=$provider model=$modelId)",
        )
    }

    private fun buildChatStreamResponse(
        state: StreamAccumulationState,
        params: ChatCompletionCreateParams,
        chatId: ChatId?,
        userMessageId: MessageId?,
        assistantMessageId: MessageId?,
    ): StreamedOpenAiResponse {
        val functionCalls = mutableListOf<ToolCallRequest>()
        val providerToolCallIds = mutableListOf<String>()
        val providerToolItemIds = mutableListOf<String>()

        state.trackedToolCalls.entries.sortedBy { it.key }.forEach { (_, tracked) ->
            val request =
                streamedToolCallRequest(
                    tracked = tracked,
                    params = params,
                    chatId = chatId,
                    userMessageId = userMessageId,
                    assistantMessageId = assistantMessageId,
                ) ?: return@forEach
            functionCalls.add(request)
            providerToolCallIds.add(tracked.id ?: "")
            providerToolItemIds.add("fc_${tracked.id ?: ""}")
        }

        return StreamedOpenAiResponse(
            emittedAny = state.accumulatedText.isNotEmpty() || functionCalls.isNotEmpty(),
            functionCalls = functionCalls,
            responseId = state.responseId,
            providerToolCallIds = providerToolCallIds,
            providerToolItemIds = providerToolItemIds,
            assistantMessageText = state.accumulatedText.toString(),
            finishReason = state.finishReason,
            providerReasoningContent = state.accumulatedReasoning.toString().takeIf { it.isNotBlank() },
            inputTokens = state.inputTokens,
            outputTokens = state.outputTokens,
            reasoningTokens = state.reasoningTokens,
            cacheReadInputTokens = state.cacheReadInputTokens,
            cacheWriteInputTokens = state.cacheWriteInputTokens,
            costUsd = state.costUsd,
        )
    }

    private fun streamedToolCallRequest(
        tracked: TrackedToolCall,
        params: ChatCompletionCreateParams,
        chatId: ChatId?,
        userMessageId: MessageId?,
        assistantMessageId: MessageId?,
    ): ToolCallRequest? {
        val toolName = tracked.name ?: return null
        val argsJson =
            if (tracked.argsTruncated) {
                OpenAiSdkStreamCaps.TOOL_ARGS_TRUNCATED_PAYLOAD
            } else {
                tracked.arguments.toString()
            }
        return ToolCallRequest(
            toolName = requireNotNull(toolName) { "Tracked tool call must have a name" },
            argumentsJson = argsJson,
            provider = provider,
            modelType = modelType,
            modelId = params.model().map { it.toString() }.orElse(modelId),
            chatId = chatId,
            userMessageId = userMessageId,
            assistantMessageId = assistantMessageId,
        )
    }

    suspend fun streamResponses(
        params: ResponseCreateParams,
        chatId: ChatId? = null,
        userMessageId: MessageId? = null,
        assistantMessageId: MessageId? = null,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ): StreamedOpenAiResponse {
        logResponsesRequest(params)
        val handler =
            OpenAiResponseStreamHandler(
                provider = provider,
                modelId = params.model().map { it.toString() }.orElse(modelId),
                modelType = modelType,
                loggingPort = loggingPort,
                tag = tag,
                chatId = chatId,
                userMessageId = userMessageId,
                assistantMessageId = assistantMessageId,
                emitEvent = emitEvent,
            )
        var state = StreamState()

        try {
            client.responses().createStreaming(params).use { streamResponse ->
                val iterator = streamResponse.stream().iterator()
                while (currentCoroutineContext().isActive && runInterruptible { iterator.hasNext() }) {
                    val event = runInterruptible { iterator.next() }
                    state = handler.handleEvent(event, state)
                }
                if (!state.receivedTerminalEvent && currentCoroutineContext().isActive) {
                    loggingPort.warning(
                        tag,
                        "Responses stream ended without terminal event model=$modelId " +
                            "outputTextDeltas=${state.outputTextDeltaCount} " +
                            "reasoningTextDeltas=${state.reasoningTextDeltaCount} " +
                            "toolCalls=${state.toolCallRequests.size}",
                    )
                    throw RuntimeException(
                        "Model stream ended unexpectedly without finish signal " +
                            "(provider=$provider model=$modelId)",
                    )
                }
            }
        } catch (e: OpenAIServiceException) {
            val detail = describeException(e)
            throw RuntimeException(detail, e)
        }

        return handler.toStreamedResponse(state)
    }

    private suspend fun processStreamEvent(
        event: com.openai.models.chat.completions.ChatCompletionChunk,
        state: StreamAccumulationState,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ): Boolean {
        if (state.responseId == null) {
            state.responseId = event.idOrThrow()
        }
        accumulateOpenAiStreamUsage(event, state.usageAccumulator)
        val choices = event.choicesOrThrow()
        if (choices.isEmpty()) {
            loggingPort.debug(tag, "Chat stream chunk had no choices model=$modelId")
            return false
        }
        val choice = choices[0]
        val delta = choice.deltaOrThrow()

        if (processTextDelta(delta, state, emitEvent)) {
            state.finishReason = "length"
            state.finishedEmitted = true
            return true
        }

        processToolCallDeltas(delta, state)

        val reasoningText = openAiChatDeltaReasoningText(delta._allProperties())
        if (reasoningText != null) {
            state.accumulatedReasoning.append(reasoningText)
            emitEvent(InferenceEvent.Thinking(reasoningText, modelType))
        }

        if (choice.finishReason().isPresent) {
            state.finishReason = choice.finishReason().get().toString()
            loggingPort.debug(
                tag,
                @Suppress("MaxLineLength")
                "Chat stream finished model=$modelId finishReason=${state.finishReason} outputTextDeltas=${state.outputTextDeltaCount}",
            )
            state.finishedEmitted = true
        }
        return false
    }

    /**
     * Appends any text content from this delta to `state.accumulatedText` and emits a partial
     * response event. Returns `true` if the accumulator just hit the assistant-text cap and the
     * stream loop should stop.
     */
    private suspend fun processTextDelta(
        delta: com.openai.models.chat.completions.ChatCompletionChunk.Choice.Delta,
        state: StreamAccumulationState,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ): Boolean {
        if (!delta.content().isPresent) return false
        val text = delta.content().get()
        if (text.isEmpty()) return false
        if (OpenAiSdkStreamCaps.isDeltaChunkOversize(text.length)) {
            loggingPort.warning(
                tag,
                @Suppress("MaxLineLength")
                "Dropping oversized text delta model=$modelId chunkChars=${text.length} max=${OpenAiSdkStreamCaps.MAX_DELTA_CHUNK_CHARS}",
            )
            return false
        }
        state.outputTextDeltaCount++
        state.accumulatedText.append(text)
        emitEvent(InferenceEvent.PartialResponse(text, modelType))
        return OpenAiSdkStreamCaps.applyAssistantTextCap(
            state.accumulatedText,
            loggingPort,
            tag,
            modelId,
        )
    }

    private fun processToolCallDeltas(
        delta: com.openai.models.chat.completions.ChatCompletionChunk.Choice.Delta,
        state: StreamAccumulationState,
    ) {
        if (!delta.toolCalls().isPresent) return
        delta.toolCalls().get().forEach { toolCallDelta ->
            val index = toolCallDelta.indexOrThrow()
            val tracked = state.trackedToolCalls.getOrPut(index) { TrackedToolCall() }
            toolCallDelta.id().ifPresent { tracked.id = it }
            toolCallDelta.function().ifPresent { functionDelta ->
                functionDelta.name().ifPresent { tracked.name = it }
                functionDelta.arguments().ifPresent { argsChunk ->
                    appendToolArgsChunk(tracked, argsChunk)
                }
            }
        }
    }

    private fun appendToolArgsChunk(
        tracked: TrackedToolCall,
        argsChunk: String,
    ) {
        if (tracked.argsTruncated) return
        val rejected =
            OpenAiSdkStreamCaps.appendToolArgsChunkOrReject(
                builder = tracked.arguments,
                chunk = argsChunk,
                toolName = tracked.name,
                loggingPort = loggingPort,
                tag = tag,
                modelId = modelId,
            )
        if (rejected) {
            tracked.argsTruncated = true
        }
    }

    private class StreamAccumulationState(
        val accumulatedText: StringBuilder = StringBuilder(),
        var responseId: String? = null,
        var finishReason: String? = null,
        var finishedEmitted: Boolean = false,
        var outputTextDeltaCount: Int = 0,
        val accumulatedReasoning: StringBuilder = StringBuilder(),
        val trackedToolCalls: MutableMap<Long, TrackedToolCall> = mutableMapOf(),
        val usageAccumulator: OpenAiStreamUsageAccumulator = OpenAiStreamUsageAccumulator(),
    ) {
        val inputTokens: Int? get() = usageAccumulator.inputTokens
        val outputTokens: Int? get() = usageAccumulator.outputTokens
        val reasoningTokens: Int? get() = usageAccumulator.reasoningTokens
        val cacheReadInputTokens: Int? get() = usageAccumulator.cacheReadInputTokens
        val cacheWriteInputTokens: Int? get() = usageAccumulator.cacheWriteInputTokens
        val costUsd: BigDecimal? get() = usageAccumulator.costUsd
    }

    private data class TrackedToolCall(
        var id: String? = null,
        var name: String? = null,
        val arguments: StringBuilder = StringBuilder(),
        var argsTruncated: Boolean = false,
    )

    private fun logChatRequest(params: ChatCompletionCreateParams) {
        val bodyChars = serializeBody(params._body()).length
        loggingPort.debug(
            tag,
            "Chat Completions request provider=$provider model=$modelId baseUrl=${baseUrl ?: "<default>"} bodyChars=$bodyChars",
        )
    }

    private fun logResponsesRequest(params: ResponseCreateParams) {
        val bodyChars = serializeBody(params._body()).length
        loggingPort.debug(
            tag,
            "Responses request provider=$provider model=$modelId baseUrl=${baseUrl ?: "<default>"} bodyChars=$bodyChars",
        )
    }

    fun describeException(e: Exception): String {
        val baseMessage =
            buildString {
                append("exception=")
                append(e::class.java.simpleName)
                e.message?.takeIf { it.isNotBlank() }?.let {
                    append(" message=")
                    append(it)
                }
            }

        if (e !is OpenAIServiceException) {
            return baseMessage
        }

        return buildString {
            append(baseMessage)
            append(" status=")
            append(e.statusCode())
            safeOptionalField { e.code() }?.let {
                append(" code=")
                append(it)
            }
            safeOptionalField { e.type() }?.let {
                append(" type=")
                append(it)
            }
            safeOptionalField { e.param() }?.let {
                append(" param=")
                append(it)
            }
            val body = safeSerializeBody(e)
            if (body.isNotBlank()) {
                append(" body=")
                append(
                    sharedTruncateForLogs(
                        com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
                            .scrub(body)
                            .orEmpty(),
                    ),
                )
            }
        }
    }

    private fun safeOptionalField(read: () -> Optional<String>): String? =
        runCatching { read().orElse(null) }
        .getOrElse { error ->
            loggingPort.warning(
                tag,
                @Suppress("MaxLineLength")
                "Skipping malformed API error field while formatting exception. fieldError=${error.message ?: error::class.java.simpleName}",
            )
            null
        }

    private fun safeSerializeBody(throwable: OpenAIServiceException): String =
        runCatching { serializeBody(throwable.body()) }
        .getOrElse { error ->
            loggingPort.warning(
                tag,
                "Skipping API error body while formatting exception. bodyError=${error.message ?: error::class.java.simpleName}",
            )
            ""
        }

    private fun serializeBody(body: Any): String = OpenAiWireJsonSerializer.serializeBody(body)
}

internal fun openAiChatDeltaReasoningText(additionalProperties: Map<String, JsonValue>): String? {
    val directReasoning =
        listOf("reasoning_content", "reasoning")
            .firstNotNullOfOrNull { key ->
                additionalProperties[key]
                    ?.convert(String::class.java)
                    ?.takeIf { value -> value.isNotBlank() }
            }
    if (directReasoning != null) return directReasoning

    return additionalProperties["reasoning_details"]
        ?.let(::reasoningDetailsText)
        ?.takeIf { text -> text.isNotBlank() }
}

private fun reasoningDetailsText(value: JsonValue): String {
    val details =
        runCatching {
            value.convert(
                object : TypeReference<List<Map<String, Any?>>>() {},
            )
        }.getOrNull().orEmpty()

    return details.joinToString(separator = "") { detail ->
        when (detail["type"]) {
            "reasoning.text" -> detail["text"] as? String
            "reasoning.summary" -> detail["summary"] as? String
            else -> null
        }.orEmpty()
    }
}
