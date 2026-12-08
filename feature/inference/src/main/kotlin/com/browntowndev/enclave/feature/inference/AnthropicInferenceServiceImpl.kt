package com.browntowndev.enclave.feature.inference
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.anthropic.client.AnthropicClient
import com.anthropic.core.JsonValue
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.RawMessageStreamEvent
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentLoopToolCatalogJson
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.InferenceNetworkException
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.port.inference.InferenceEvent
import com.browntowndev.enclave.domain.port.inference.LoggingPort
import com.browntowndev.enclave.domain.port.inference.ToolEnvelopeParserPort
import com.browntowndev.enclave.domain.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.domain.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.feature.inference.appendonly.ProviderAppendOnlyContext
import com.browntowndev.enclave.feature.inference.appendonly.ProviderAppendOnlyContextFactory
import com.browntowndev.enclave.feature.inference.appendonly.ResolvedSidecar
import com.browntowndev.enclave.feature.inference.appendonly.ensureAppendOnlyContext
import com.browntowndev.enclave.feature.inference.appendonly.toAppendOnlySyncMessages
import com.browntowndev.enclave.feature.inference.appendonly.toToolsFingerprint
import com.browntowndev.enclave.feature.inference.telemetry.AnthropicReasoningTokenExtractor
import com.browntowndev.enclave.feature.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.feature.inference.telemetry.emitInferenceExecutionOutcome
import com.browntowndev.enclave.feature.inference.wire.describeInferenceException
import com.browntowndev.enclave.feature.inference.wire.lastNonToolResultUserIndex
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

    companion object {
        private const val TAG = "AnthropicInferenceService"
        private const val PROVIDER = "ANTHROPIC"
        const val DEFAULT_PROVIDER_LABEL = "Anthropic"
        private val TOOL_INPUT_JSON_MAPPER = ObjectMapper()
    }

    private var appendOnlyContext: ProviderAppendOnlyContext? = null

    internal fun appendOnlyContextForTests(): ProviderAppendOnlyContext? = appendOnlyContext

    @Volatile
    private var activeToolCatalogJson: String = AgentLoopToolCatalogJson.EMPTY_ARRAY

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
            activeToolCatalogJson = AgentLoopToolCatalogJson.jsonForCatalog(options.toolCatalog)
            val timing =
                telemetrySupport?.let {
                    com.browntowndev.enclave.feature.inference.telemetry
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
                errorMessage = e.message,
                baseUrl = baseUrl,
                loggingPort = loggingPort,
            )
            throw e
        } catch (e: java.io.IOException) {
            loggingPort.error(TAG, "completeSingleTurn network failure: ${describeException(e)}", e)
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
            loggingPort.error(TAG, "completeSingleTurn failed: ${describeException(e)}", e)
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

    private fun describeException(throwable: Throwable): String = describeInferenceException(throwable)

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

            while (currentCoroutineContext().isActive && runInterruptible { iterator.hasNext() }) {
                val event = runInterruptible { iterator.next() }
                if (event.messageStart().isPresent) {
                    val usage =
                        event
                            .messageStart()
                            .get()
                            .message()
                            .usage()
                    inputTokens = usage.inputTokens().toInt()
                    outputTokens = usage.outputTokens().toInt()
                    // messageStart is guaranteed-first in the Anthropic streaming protocol, so an
                    // unconditional assignment here is intentional. Use the same guarded override
                    // pattern as the cache fields below so the semantics are uniform.
                    AnthropicReasoningTokenExtractor.extract(usage)?.let { reasoningTokens = it }
                    val cacheCreationOpt = usage.cacheCreationInputTokens()
                    val cacheReadOpt = usage.cacheReadInputTokens()
                    loggingPort.debug(
                        TAG,
                        @Suppress("MaxLineLength")
                        "Anthropic messageStart usage provider=$providerLabel model=$modelId inputTokens=$inputTokens outputTokens=$outputTokens reasoningTokens=$reasoningTokens cacheCreation=${cacheCreationOpt.map { it.toString() }.orElse("absent")} cacheRead=${cacheReadOpt.map { it.toString() }.orElse("absent")}",
                    )
                    cacheCreationInputTokens = cacheCreationOpt.map { it.toInt() }.orElse(null)
                    cacheReadInputTokens = cacheReadOpt.map { it.toInt() }.orElse(null)
                }
                val contentBlockStart = event.contentBlockStart()
                if (contentBlockStart.isPresent) {
                    val startEvent = contentBlockStart.get()
                    val block = contentBlockStart.get().contentBlock()
                    val startText = block.text().map { it.text() }.orElse("")
                    if (startText.isNotEmpty()) {
                        outputTextDeltaCount++
                        emittedAny = true
                        emitEvent(InferenceEvent.PartialResponse(startText, modelType))
                    }

                    val startThinking = block.thinking().map { it.thinking() }.orElse("")
                    if (startThinking.isNotEmpty()) {
                        thinkingTextDeltaCount++
                        emittedAny = true
                        emitEvent(InferenceEvent.Thinking(startThinking, modelType))
                    }
                    if (block.isToolUse()) {
                        val startedToolUse = block.asToolUse()
                        pendingToolUses[startEvent.index()] =
                            PendingToolUse(
                                id = startedToolUse.id(),
                                toolName = startedToolUse.name(),
                                initialInput = startedToolUse._input(),
                            )
                    }
                }
                val contentBlockDelta = event.contentBlockDelta()
                if (contentBlockDelta.isPresent) {
                    val deltaEvent = contentBlockDelta.get()
                    val delta = deltaEvent.delta()
                    val textDelta = delta.text()
                    if (textDelta.isPresent) {
                        val text = textDelta.get().text()
                        if (text.isNotEmpty()) {
                            outputTextDeltaCount++
                            emittedAny = true
                            emitEvent(InferenceEvent.PartialResponse(text, modelType))
                        }
                    }
                    val thinkingDelta = delta.thinking()
                    if (thinkingDelta.isPresent) {
                        val text = thinkingDelta.get().thinking()
                        if (text.isNotEmpty()) {
                            thinkingTextDeltaCount++
                            emittedAny = true
                            emitEvent(InferenceEvent.Thinking(text, modelType))
                        }
                    }
                    val inputJsonDelta = delta.inputJson()
                    if (inputJsonDelta.isPresent) {
                        pendingToolUses[deltaEvent.index()]
                            ?.streamedInputJson
                            ?.append(inputJsonDelta.get().partialJson())
                    }
                }
                if (event.messageStop().isPresent) {
                    receivedMessageStop = true
                    loggingPort.debug(
                        TAG,
                        @Suppress("MaxLineLength")
                        "Anthropic stream completed model=$modelId outputTextDeltas=$outputTextDeltaCount thinkingTextDeltas=$thinkingTextDeltaCount",
                    )
                }
                if (event.messageDelta().isPresent) {
                    val deltaEvent = event.messageDelta().get()
                    stopReason =
                        deltaEvent
                            .delta()
                            .stopReason()
                            .map { it.toString() }
                            .orElse(stopReason)
                    val usage = deltaEvent.usage()
                    outputTokens = usage.outputTokens().toInt()
                    usage.inputTokens().ifPresent { inputTokens = it.toInt() }
                    val cacheCreationDeltaOpt = usage.cacheCreationInputTokens()
                    val cacheReadDeltaOpt = usage.cacheReadInputTokens()
                    loggingPort.debug(
                        TAG,
                        @Suppress("MaxLineLength")
                        "Anthropic messageDelta usage model=$modelId cacheCreation=${cacheCreationDeltaOpt.map { it.toString() }.orElse("absent")} cacheRead=${cacheReadDeltaOpt.map { it.toString() }.orElse("absent")} priorCacheCreation=$cacheCreationInputTokens priorCacheRead=$cacheReadInputTokens",
                    )
                    if (cacheCreationDeltaOpt.isPresent) {
                        cacheCreationInputTokens = cacheCreationDeltaOpt.get().toInt()
                    }
                    if (cacheReadDeltaOpt.isPresent) {
                        cacheReadInputTokens = cacheReadDeltaOpt.get().toInt()
                    }
                    AnthropicReasoningTokenExtractor.extract(usage)?.let { reasoningTokens = it }
                    loggingPort.debug(TAG, "Anthropic stream message delta model=$modelId")
                }
            }

            if (
                isAnthropicStreamDisconnect(stopReason, receivedMessageStop) &&
                currentCoroutineContext().isActive
            ) {
                loggingPort.warning(
                    TAG,
                    "Anthropic stream ended without messageStop model=$modelId " +
                        "outputTextDeltas=$outputTextDeltaCount thinkingTextDeltas=$thinkingTextDeltaCount " +
                        "pendingToolUses=${pendingToolUses.size}",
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

            val capturedToolUses =
                pendingToolUses.entries
                    .sortedBy { it.key }
                    .mapNotNull { (_, pending) -> pending.toCapturedToolUse() }
            return StreamedAnthropicResponse(
                emittedAny = emittedAny,
                toolUses = capturedToolUses,
                stopReason = stopReason,
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                reasoningTokens = reasoningTokens,
                cacheCreationInputTokens = cacheCreationInputTokens,
                cacheReadInputTokens = cacheReadInputTokens,
            )
        }
    }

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
                toolCatalogJson = activeToolCatalogJson,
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
