package com.browntowndev.enclave.core.infrastructure.inference
import com.browntowndev.enclave.domain.model.inference.appendonly.ResolvedSidecar
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.anthropic.client.AnthropicClient
import com.anthropic.core.JsonValue
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.RawMessageStreamEvent
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.InferenceNetworkException
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.inference.ToolEnvelopeParserPort
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ProviderAppendOnlyContext
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ProviderAppendOnlyContextFactory
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ensureAppendOnlyContext
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.toAppendOnlySyncMessages
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.toToolsFingerprint
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.AnthropicReasoningTokenExtractor
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.emitInferenceExecutionOutcome
import com.browntowndev.enclave.core.infrastructure.inference.wire.describeInferenceException
import com.browntowndev.enclave.core.infrastructure.inference.wire.lastNonToolResultUserIndex
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runInterruptible

@Suppress("MaxLineLength", "MagicNumber", "LargeClass")
class AnthropicInferenceServiceImpl(
    private val client: AnthropicClient,
    private val modelId: String,
    private val modelType: ModelType,
    override val baseUrl: String? = null,
    private val loggingPort: LoggingPort,
    private val toolEnvelopeParserPort: ToolEnvelopeParserPort,
    @Suppress("UnusedPrivateProperty") // Injected for mutation tests; streaming holdback lives in core/agent.
    private val toolStreamGatePort: ToolStreamGatePort,
    private val telemetrySupport: InferenceTelemetrySupport? = null,
    private val telemetryEventPort: TelemetryEventPort? = null,
    private val providerLabel: String = DEFAULT_PROVIDER_LABEL,
    private val decryptBytes: ((ByteArray) -> ByteArray?)? = null,
) : RustCompatibleInferenceService {
    private data class StreamedAnthropicResponse(
        val emittedAny: Boolean,
        val toolUses: List<CapturedToolUse>,
        val stopReason: String?,
        val inputTokens: Int? = null,
        val outputTokens: Int? = null,
        val reasoningTokens: Int? = null,
        val cacheCreationInputTokens: Int? = null,
        val cacheReadInputTokens: Int? = null,
    )

    private data class CapturedToolUse(
        val id: String,
        val toolName: String,
        val argumentsJson: String,
    )

    private data class PendingToolUse(
        val id: String,
        val toolName: String,
        val initialInput: JsonValue,
        val streamedInputJson: StringBuilder = StringBuilder(),
    )

    private class AnthropicStreamState {
        var emittedAny = false
        var outputTextDeltaCount = 0
        var thinkingTextDeltaCount = 0
        var stopReason: String? = null
        var receivedMessageStop = false
        var inputTokens: Int? = null
        var outputTokens: Int? = null
        var reasoningTokens: Int? = null
        var cacheCreationInputTokens: Int? = null
        var cacheReadInputTokens: Int? = null
        val pendingToolUses = mutableMapOf<Long, PendingToolUse>()
    }

    companion object {
        private const val TAG = "AnthropicInferenceService"
        private const val PROVIDER = "ANTHROPIC"
        const val DEFAULT_PROVIDER_LABEL = "Anthropic"
        private val TOOL_INPUT_JSON_MAPPER = ObjectMapper()
    }

    private var appendOnlyContext: ProviderAppendOnlyContext? = null

    internal fun appendOnlyContextForTests(): ProviderAppendOnlyContext? = appendOnlyContext

    @Volatile
    private var activeToolNames: List<String> = emptyList()

    override fun sendPrompt(
        prompt: String,
        closeConversation: Boolean,
    ): Flow<InferenceEvent> = error("sendPrompt not supported; all Anthropic services are wrapped by RustLoopInferenceService")

    override fun sendPrompt(
        prompt: String,
        options: GenerationOptions,
        closeConversation: Boolean,
    ): Flow<InferenceEvent> = error("sendPrompt not supported; all Anthropic services are wrapped by RustLoopInferenceService")

    override suspend fun setHistory(messages: List<ChatMessage>) {
        resetAppendOnlyForNewPrompt()
    }

    internal fun clearAppendOnlyOnRustCompactionBoundary(revisionAfter: Long? = null) {
        appendOnlyContext?.clearOnRustCompactionBoundary(revisionAfter)
    }

    @Suppress("UnusedParameter")
    internal fun resetAppendOnlyForNewPrompt(chatId: ChatId? = null) {
        appendOnlyContext?.invalidate()
        appendOnlyContext = null
    }

    override suspend fun closeSession() {
        appendOnlyContext?.invalidate()
        appendOnlyContext = null
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    override suspend fun completeSingleTurn(
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        contextSidecars: String?,
        availableTools: List<ToolDefinition>,
        allowToolCall: Boolean,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
        options: GenerationOptions,
        onLifecycleEvent: suspend (InferenceEvent) -> Unit,
    ): AgentModelTurnResult {
        val startedAtMs = System.currentTimeMillis()
        val resolvedModelId = options.modelId ?: modelId
        try {
            activeToolNames = options.toolCatalog.map { it.name }
            val timing =
                telemetrySupport?.let {
                    com.browntowndev.enclave.core.infrastructure.inference.telemetry
                        .InferenceTurnTiming()
                }
            val captureContext = telemetrySupport?.captureContext(options)
            val appendOnly = wireAppendOnlyForTurn(
                sessionMessages = sessionMessages,
                systemPrompt = systemPrompt,
                availableTools = availableTools,
                options = options,
            )
            val wireSidecar = appendOnly.resolveContextSidecarsForWire(contextSidecars)

            val params = AnthropicRequestMapper.mapSessionToMessageParams(
                modelId = modelId,
                sessionMessages = sessionMessages,
                systemPrompt = systemPrompt,
                availableTools = availableTools,
                allowToolCall = allowToolCall,
                options = options,
                appendOnly = appendOnly,
                wireSidecar = wireSidecar,
                toolInputProperties = ::toolUseInputProperties,
                decryptBytes = decryptBytes,
            )

            val accumulatedText = StringBuilder()
            val response =
                streamMessages(params) { event ->
                    when (event) {
                        is InferenceEvent.PartialResponse -> {
                            timing?.markFirstOutput()
                            accumulatedText.append(event.chunk)
                            onTextToken(event.chunk)
                        }
                        is InferenceEvent.Thinking -> {
                            timing?.markFirstOutput()
                            onThinkingToken(event.chunk)
                        }
                        else -> {}
                    }
                }
            val useCaching = AnthropicPromptCacheSupport.supportsPromptCaching(options.modelId ?: modelId)
            loggingPort.debug(
                TAG,
                @Suppress("MaxLineLength")
                "Anthropic cache outcome model=$modelId useCaching=$useCaching cacheCreationInputTokens=${response.cacheCreationInputTokens} cacheReadInputTokens=${response.cacheReadInputTokens} inputTokens=${response.inputTokens} stopReason=${response.stopReason}",
            )

            val toolCalls =
                response.toolUses.map { tu ->
                    AgentRawToolCall(id = tu.id, name = tu.toolName, argumentsJson = tu.argumentsJson)
                }
            val bufferedText = accumulatedText.toString()

            val telemetry =
                if (telemetrySupport != null && timing != null && captureContext != null) {
                    telemetrySupport.anthropicTurnTelemetry(
                        context = captureContext,
                        providerLabel = providerLabel,
                        modelId = modelId,
                        modelLabel = modelId,
                        timing = timing,
                        inputTokens = response.inputTokens,
                        outputTokens = response.outputTokens,
                        reasoningTokens = response.reasoningTokens,
                        cacheCreationInputTokens = response.cacheCreationInputTokens,
                        cacheReadInputTokens = response.cacheReadInputTokens,
                        savedPricing = options.apiModelPricing,
                    )
                } else {
                    null
                }

            freezeContextSidecarIfPresent(
                appendOnly = appendOnly,
                contextSidecars = wireSidecar,
                tailInsertIndex = sessionMessages.lastNonToolResultUserIndex().coerceAtLeast(0),
            )

            return AgentModelTurnResult(
                assistantText = bufferedText.takeIf { it.isNotBlank() },
                toolCalls = toolCalls,
                finishReason =
                    if (toolCalls.isNotEmpty()) {
                        AgentFinishReason.ToolUse
                    } else {
                        response.stopReason
                            ?.let { ProviderFinishReasonMapper.fromAnthropic(it, bufferedText).finishReason }
                            ?: AgentFinishReason.Stop
                    },
                telemetry = telemetry,
            ).also {
                telemetryEventPort.emitInferenceExecutionOutcome(
                    startedAtMs = startedAtMs,
                    provider = providerLabel,
                    modelId = resolvedModelId,
                    success = true,
                    tokenCount = response.outputTokens,
                    inputTokens = response.inputTokens,
                    cacheReadInputTokens = response.cacheReadInputTokens,
                    baseUrl = baseUrl,
                    loggingPort = loggingPort,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: InferenceNetworkException) {
            telemetryEventPort.emitInferenceExecutionOutcome(
                startedAtMs = startedAtMs,
                provider = providerLabel,
                modelId = resolvedModelId,
                success = false,
                severity = TelemetrySeverity.WARNING,
                errorType = OperationErrorType.NETWORK_OFFLINE,
                errorMessage = e.message,
                baseUrl = baseUrl,
                loggingPort = loggingPort,
            )
            throw e
        } catch (e: java.io.IOException) {
            telemetryEventPort.emitInferenceExecutionOutcome(
                startedAtMs = startedAtMs,
                provider = providerLabel,
                modelId = resolvedModelId,
                success = false,
                severity = TelemetrySeverity.WARNING,
                errorMessage = e.message,
                baseUrl = baseUrl,
                loggingPort = loggingPort,
            )
            throw InferenceNetworkException(
                provider = PROVIDER,
                message = e.message ?: "Connection error",
                cause = e,
            )
        } catch (e: Exception) {
            telemetryEventPort.emitInferenceExecutionOutcome(
                startedAtMs = startedAtMs,
                provider = providerLabel,
                modelId = resolvedModelId,
                success = false,
                severity = TelemetrySeverity.ERROR,
                errorMessage = e.message,
                baseUrl = baseUrl,
                loggingPort = loggingPort,
            )
            throw e
        }
    }

    private fun freezeContextSidecarIfPresent(
        appendOnly: ProviderAppendOnlyContext,
        contextSidecars: ResolvedSidecar?,
        tailInsertIndex: Int,
    ) {
        if (contextSidecars != null) {
            appendOnly.endTurnFreezeSidecar(
                sidecarText = contextSidecars.text,
                markerId = contextSidecars.markerId,
                mappedInsertIndex = tailInsertIndex,
            )
        }
    }

    private fun wireAppendOnlyForTurn(
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        availableTools: List<ToolDefinition>,
        options: GenerationOptions,
    ): ProviderAppendOnlyContext {
        appendOnlyContext =
            ProviderAppendOnlyContextFactory.ensureAppendOnlyContext(
                current = appendOnlyContext,
                onLogCleared = { reason ->
                    loggingPort.warning(TAG, "Append-only message log cleared: $reason")
                },
            )
        val appendOnly = requireNotNull(appendOnlyContext)
        appendOnly.ensureStablePrefix(
            systemPrompt = systemPrompt,
            toolsFingerprint = availableTools.toToolsFingerprint(),
        )
        appendOnly.syncMessages(
            sessionMessages.toAppendOnlySyncMessages(),
            transcriptRevision = options.transcriptRevision,
        )
        return appendOnly
    }

    private fun logRequest(params: com.anthropic.models.messages.MessageCreateParams) {
        loggingPort.debug(
            TAG,
            "Messages API request provider=$PROVIDER model=$modelId baseUrl=${baseUrl ?: "<default>"} " +
                "messages=${params.messages().size} maxTokens=${params.maxTokens()}",
        )
    }

    private suspend fun streamMessages(
        params: MessageCreateParams,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ): StreamedAnthropicResponse {
        logRequest(params)
        client.messages().createStreaming(params).use { streamResponse ->
            val iterator = streamResponse.stream().iterator()
            val state = AnthropicStreamState()

            while (currentCoroutineContext().isActive && runInterruptible { iterator.hasNext() }) {
                val event = runInterruptible { iterator.next() }
                handleMessageStart(event = event, state = state)
                handleContentBlockStart(event = event, state = state, emitEvent = emitEvent)
                handleContentBlockDelta(event = event, state = state, emitEvent = emitEvent)
                handleMessageStop(event = event, state = state)
                handleMessageDelta(event = event, state = state)
            }

            requireAnthropicMessageStop(state)
            return StreamedAnthropicResponse(
                emittedAny = state.emittedAny,
                toolUses = capturedAnthropicToolUses(state),
                stopReason = state.stopReason,
                inputTokens = state.inputTokens,
                outputTokens = state.outputTokens,
                reasoningTokens = state.reasoningTokens,
                cacheCreationInputTokens = state.cacheCreationInputTokens,
                cacheReadInputTokens = state.cacheReadInputTokens,
            )
        }
    }

    private fun handleMessageStart(
        event: RawMessageStreamEvent,
        state: AnthropicStreamState,
    ) {
        if (!event.messageStart().isPresent) return
        val usage =
            event
                .messageStart()
                .get()
                .message()
                .usage()
        state.inputTokens = usage.inputTokens().toInt()
        state.outputTokens = usage.outputTokens().toInt()
        // messageStart is guaranteed-first in the Anthropic streaming protocol, so an
        // unconditional assignment here is intentional. Use the same guarded override
        // pattern as the cache fields below so the semantics are uniform.
        AnthropicReasoningTokenExtractor.extract(usage)?.let { state.reasoningTokens = it }
        val cacheCreationOpt = usage.cacheCreationInputTokens()
        val cacheReadOpt = usage.cacheReadInputTokens()
        loggingPort.debug(
            TAG,
            @Suppress("MaxLineLength")
            "Anthropic messageStart usage provider=$providerLabel model=$modelId inputTokens=${state.inputTokens} outputTokens=${state.outputTokens} reasoningTokens=${state.reasoningTokens} cacheCreation=${cacheCreationOpt.map { it.toString() }.orElse("absent")} cacheRead=${cacheReadOpt.map { it.toString() }.orElse("absent")}",
        )
        state.cacheCreationInputTokens = cacheCreationOpt.map { it.toInt() }.orElse(null)
        state.cacheReadInputTokens = cacheReadOpt.map { it.toInt() }.orElse(null)
    }

    private suspend fun handleContentBlockStart(
        event: RawMessageStreamEvent,
        state: AnthropicStreamState,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ) {
        val contentBlockStart = event.contentBlockStart()
        if (!contentBlockStart.isPresent) return
        val startEvent = contentBlockStart.get()
        val block = contentBlockStart.get().contentBlock()
        val startText = block.text().map { it.text() }.orElse("")
        if (startText.isNotEmpty()) {
            state.outputTextDeltaCount++
            state.emittedAny = true
            emitEvent(InferenceEvent.PartialResponse(startText, modelType))
        }
        val startThinking = block.thinking().map { it.thinking() }.orElse("")
        if (startThinking.isNotEmpty()) {
            state.thinkingTextDeltaCount++
            state.emittedAny = true
            emitEvent(InferenceEvent.Thinking(startThinking, modelType))
        }
        if (block.isToolUse()) {
            val startedToolUse = block.asToolUse()
            state.pendingToolUses[startEvent.index()] =
                PendingToolUse(
                    id = startedToolUse.id(),
                    toolName = startedToolUse.name(),
                    initialInput = startedToolUse._input(),
                )
        }
    }

    private suspend fun handleContentBlockDelta(
        event: RawMessageStreamEvent,
        state: AnthropicStreamState,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ) {
        if (!event.contentBlockDelta().isPresent) return
        emitTextDeltaIfPresent(event = event, state = state, emitEvent = emitEvent)
        emitThinkingDeltaIfPresent(event = event, state = state, emitEvent = emitEvent)
        appendInputJsonDelta(event = event, state = state)
    }

    private suspend fun emitTextDeltaIfPresent(
        event: RawMessageStreamEvent,
        state: AnthropicStreamState,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ) {
        val textDelta = event.contentBlockDelta().get().delta().text()
        if (!textDelta.isPresent) return
        val text = textDelta.get().text()
        if (text.isEmpty()) return
        state.outputTextDeltaCount++
        state.emittedAny = true
        emitEvent(InferenceEvent.PartialResponse(text, modelType))
    }

    private suspend fun emitThinkingDeltaIfPresent(
        event: RawMessageStreamEvent,
        state: AnthropicStreamState,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ) {
        val thinkingDelta = event.contentBlockDelta().get().delta().thinking()
        if (!thinkingDelta.isPresent) return
        val text = thinkingDelta.get().thinking()
        if (text.isEmpty()) return
        state.thinkingTextDeltaCount++
        state.emittedAny = true
        emitEvent(InferenceEvent.Thinking(text, modelType))
    }

    private fun appendInputJsonDelta(
        event: RawMessageStreamEvent,
        state: AnthropicStreamState,
    ) {
        val deltaEvent = event.contentBlockDelta().get()
        val inputJsonDelta = deltaEvent.delta().inputJson()
        if (!inputJsonDelta.isPresent) return
        state.pendingToolUses[deltaEvent.index()]
            ?.streamedInputJson
            ?.append(inputJsonDelta.get().partialJson())
    }

    private fun handleMessageStop(
        event: RawMessageStreamEvent,
        state: AnthropicStreamState,
    ) {
        if (!event.messageStop().isPresent) return
        state.receivedMessageStop = true
        loggingPort.debug(
            TAG,
            @Suppress("MaxLineLength")
            "Anthropic stream completed model=$modelId outputTextDeltas=${state.outputTextDeltaCount} thinkingTextDeltas=${state.thinkingTextDeltaCount}",
        )
    }

    private fun handleMessageDelta(
        event: RawMessageStreamEvent,
        state: AnthropicStreamState,
    ) {
        if (!event.messageDelta().isPresent) return
        val deltaEvent = event.messageDelta().get()
        state.stopReason =
            deltaEvent
                .delta()
                .stopReason()
                .map { it.toString() }
                .orElse(state.stopReason)
        val usage = deltaEvent.usage()
        state.outputTokens = usage.outputTokens().toInt()
        usage.inputTokens().ifPresent { state.inputTokens = it.toInt() }
        val cacheCreationDeltaOpt = usage.cacheCreationInputTokens()
        val cacheReadDeltaOpt = usage.cacheReadInputTokens()
        loggingPort.debug(
            TAG,
            @Suppress("MaxLineLength")
            "Anthropic messageDelta usage model=$modelId cacheCreation=${cacheCreationDeltaOpt.map { it.toString() }.orElse("absent")} cacheRead=${cacheReadDeltaOpt.map { it.toString() }.orElse("absent")} priorCacheCreation=${state.cacheCreationInputTokens} priorCacheRead=${state.cacheReadInputTokens}",
        )
        if (cacheCreationDeltaOpt.isPresent) {
            state.cacheCreationInputTokens = cacheCreationDeltaOpt.get().toInt()
        }
        if (cacheReadDeltaOpt.isPresent) {
            state.cacheReadInputTokens = cacheReadDeltaOpt.get().toInt()
        }
        AnthropicReasoningTokenExtractor.extract(usage)?.let { state.reasoningTokens = it }
        loggingPort.debug(TAG, "Anthropic stream message delta model=$modelId")
    }

    private suspend fun requireAnthropicMessageStop(state: AnthropicStreamState) {
        val disconnected =
            isAnthropicStreamDisconnect(state.stopReason, state.receivedMessageStop) &&
                currentCoroutineContext().isActive
        if (!disconnected) return
        loggingPort.warning(
            TAG,
            "Anthropic stream ended without messageStop model=$modelId " +
                "outputTextDeltas=${state.outputTextDeltaCount} thinkingTextDeltas=${state.thinkingTextDeltaCount} " +
                "pendingToolUses=${state.pendingToolUses.size}",
        )
        // Throw for every truncated stream — including thinking-only (CoT) and
        // mid-tool-use truncation — so the agent loop retries instead of treating
        // a dropped connection as a completed turn. The message must contain
        // "stream ended unexpectedly" so retry classification treats it as transient.
        throw RuntimeException(
            "Model stream ended unexpectedly without finish signal " +
                "(provider=$PROVIDER model=$modelId)",
        )
    }

    private fun capturedAnthropicToolUses(state: AnthropicStreamState): List<CapturedToolUse> =
        state.pendingToolUses.entries
            .sortedBy { it.key }
            .mapNotNull { (_, pending) -> pending.toCapturedToolUse() }

    private fun PendingToolUse.toCapturedToolUse(): CapturedToolUse? =
        runCatching {
            CapturedToolUse(
                id = id,
                toolName = toolName,
                argumentsJson =
                    if (streamedInputJson.isNotEmpty()) {
                        toolUseArgumentsJson(toolName, streamedInputJson.toString())
                    } else {
                        toolUseArgumentsJson(toolName, initialInput)
                    },
            )
        }.getOrElse { e ->
            loggingPort.warning(TAG, "Skipping tool use with malformed/truncated JSON: tool=$toolName cause=${e.message}")
            null
        }

    private fun toolUseArgumentsJson(
        toolName: String,
        input: JsonValue,
    ): String {
        val properties: Map<*, *> = input.convert(Map::class.java) ?: emptyMap<Any?, Any?>()
        return canonicalToolArgumentsJson(toolName, properties)
    }

    private fun toolUseArgumentsJson(
        toolName: String,
        inputJson: String,
    ): String = canonicalToolArgumentsJson(toolName, parseToolInputJson(inputJson))

    private fun canonicalToolArgumentsJson(
        toolName: String,
        properties: Map<*, *>,
    ): String =
        toolEnvelopeParserPort
            .coerceProviderArguments(
                toolName = toolName,
                argsJson = TOOL_INPUT_JSON_MAPPER.writeValueAsString(properties),
                toolNames = activeToolNames,
            ).argumentsJson

    private fun toolUseInputProperties(argumentsJson: String): Map<String, JsonValue> =
        parseToolInputJson(argumentsJson).entries.associate { (key, value) ->
            key to JsonValue.from(value)
        }

    private fun parseToolInputJson(inputJson: String): Map<String, Any?> =
        runCatching {
            TOOL_INPUT_JSON_MAPPER.readValue(
                inputJson,
                object : TypeReference<Map<String, Any?>>() {},
            )
        }.getOrElse { error ->
            throw IllegalArgumentException("Tool input JSON is invalid", error)
        }
}

private fun isAnthropicStreamDisconnect(
    stopReason: String?,
    receivedMessageStop: Boolean,
): Boolean = stopReason == null && !receivedMessageStop
