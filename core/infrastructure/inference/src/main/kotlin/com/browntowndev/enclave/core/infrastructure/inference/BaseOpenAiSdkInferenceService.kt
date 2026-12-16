package com.browntowndev.enclave.core.infrastructure.inference
import com.browntowndev.enclave.domain.model.inference.appendonly.ResolvedSidecar
import com.browntowndev.enclave.domain.model.inference.appendonly.SidecarMarkerFactory
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import com.browntowndev.enclave.domain.model.inference.ApiModelParameterSupport
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.InferenceNetworkException
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.OpenAiCompatibleVolatilePlacement
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ProviderAppendOnlyContext
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ProviderAppendOnlyContextFactory
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.toAppendOnlySyncMessages
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.toToolsFingerprint
import com.browntowndev.enclave.core.infrastructure.inference.wire.AgentLoopRowKind
import com.browntowndev.enclave.core.infrastructure.inference.wire.OpenAiAssistantReplayPolicy
import com.browntowndev.enclave.core.infrastructure.inference.wire.OpenAiWireMessageMapper
import com.browntowndev.enclave.core.infrastructure.inference.wire.classify
import com.browntowndev.enclave.core.infrastructure.inference.wire.lastNonToolResultUserIndex
import com.browntowndev.enclave.core.infrastructure.inference.wire.providerReasoningContent
import com.browntowndev.enclave.core.infrastructure.inference.wire.toMetadataJsonObject
import com.browntowndev.enclave.core.infrastructure.inference.wire.truncateForLogs as sharedTruncateForLogs
import com.browntowndev.enclave.core.infrastructure.inference.openai.OpenAiWireJsonSerializer
import com.browntowndev.enclave.core.infrastructure.inference.openai.PreRetrievalContextSidecar
import com.browntowndev.enclave.core.infrastructure.inference.openai.StreamedOpenAiResponse
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTurnTiming
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.PromptCacheDiagnosticsContext
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.PromptCachePrefixDiagnostics
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.PromptCacheSidecarDiagnostics
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.emitInferenceExecutionOutcome
import com.fasterxml.jackson.core.type.TypeReference
import com.openai.client.OpenAIClient
import com.openai.core.JsonValue
import com.openai.models.chat.completions.ChatCompletionAssistantMessageParam
import com.openai.models.chat.completions.ChatCompletionContentPart
import com.openai.models.chat.completions.ChatCompletionContentPartImage
import com.openai.models.chat.completions.ChatCompletionContentPartText
import com.openai.models.chat.completions.ChatCompletionCreateParams
import com.openai.models.chat.completions.ChatCompletionMessageFunctionToolCall
import com.openai.models.chat.completions.ChatCompletionMessageParam
import com.openai.models.chat.completions.ChatCompletionStreamOptions
import com.openai.models.chat.completions.ChatCompletionSystemMessageParam
import com.openai.models.chat.completions.ChatCompletionToolChoiceOption
import com.openai.models.chat.completions.ChatCompletionToolMessageParam
import com.openai.models.chat.completions.ChatCompletionUserMessageParam
import com.openai.models.responses.ResponseCreateParams
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.concurrent.CopyOnWriteArrayList

@Suppress("LargeClass", "TooManyFunctions")
abstract class BaseOpenAiSdkInferenceService(
    protected val client: OpenAIClient,
    protected val modelId: String,
    protected val provider: String,
    protected val modelType: ModelType,
    protected val openRouterRouting: OpenRouterRoutingConfiguration? = null,
    override val baseUrl: String? = null,
    protected val loggingPort: LoggingPort,
    @Suppress("UnusedPrivateProperty") // Injected for mutation tests; streaming holdback lives in core/agent.
    private val toolStreamGatePort: ToolStreamGatePort,
    private val telemetrySupport: InferenceTelemetrySupport? = null,
    private val telemetryEventPort: TelemetryEventPort? = null,
    protected val decryptBytes: ((ByteArray) -> ByteArray?)? = null,
) : RustCompatibleInferenceService {
    companion object {
        internal const val TOOL_REPLAY_PLACEHOLDER_CONTENT = "."
    }

    protected abstract val tag: String

    /**
     * OpenAI Chat Completions wire mapper, wired with this service's assistant-replay policy so
     * subclass overrides of [normalizeAssistantContentForReplay], [applyAssistantContent], and
     * [shouldAttachProviderReasoningContent] flow through the shared [OpenAiWireMessageMapper].
     */
    private val wireMapper: OpenAiWireMessageMapper by lazy {
        OpenAiWireMessageMapper(
            tag = tag,
            modelId = modelId,
            loggingPort = loggingPort,
            assistantPolicy = baseAssistantReplayPolicy,
            decryptBytes = decryptBytes,
        )
    }

    private val baseAssistantReplayPolicy =
        object : OpenAiAssistantReplayPolicy {
            override fun normalizeContent(
                requestModelId: String,
                content: String,
                options: GenerationOptions,
                hasToolCalls: Boolean,
            ): String = normalizeAssistantContentForReplay(requestModelId, content, options, hasToolCalls)

            override fun applyContent(
                builder: ChatCompletionAssistantMessageParam.Builder,
                normalizedContent: String,
            ) = applyAssistantContent(builder, normalizedContent)

            override fun shouldAttachReasoning(
                requestModelId: String,
                options: GenerationOptions,
                reasoningContent: String?,
            ): Boolean {
                if (reasoningContent.isNullOrBlank()) return false
                // Reconstruct the metadata shape the base hook expects so subclass overrides
                // (DeepSeek strips on replay) keep working against the same signature.
                val metadata = buildJsonObject {
                    putJsonObject("provider_reasoning") {
                        put("reasoning_content", reasoningContent)
                    }
                }
                return shouldAttachProviderReasoningContent(requestModelId, options, metadata)
            }
        }

    protected open val maxImages: Int = 20

    protected open val useStrictToolSchemas: Boolean = false

    protected open fun toApiTemperature(value: Float): Double = value.toDouble()

    protected open fun toApiTopP(value: Float): Double = value.toDouble()

    protected open fun applyMaxOutputTokens(
        builder: ChatCompletionCreateParams.Builder,
        tokenLimit: Int,
        requestModelId: String,
    ) {
        builder.maxCompletionTokens(tokenLimit.toLong())
    }

    protected open fun shouldIncludeToolChoice(
        requestModelId: String,
        toolsAvailable: Boolean,
        options: GenerationOptions,
    ): Boolean = toolsAvailable

    protected open fun applyProviderChatExtras(
        builder: ChatCompletionCreateParams.Builder,
        requestModelId: String,
        options: GenerationOptions,
    ): Unit = Unit

    protected open fun shouldAttachProviderReasoningContent(
        requestModelId: String,
        options: GenerationOptions,
        metadata: JsonObject?,
    ): Boolean =
        options.includeReasoningContentOnRequest &&
            metadata.providerReasoningContent() != null

    protected open fun supportsClientToolsForModel(requestModelId: String): Boolean = true

    protected open fun supportsExplicitCacheControl(requestModelId: String): Boolean = false

    protected open fun applyPromptCacheRouting(
        builder: ChatCompletionCreateParams.Builder,
        options: GenerationOptions,
    ) {
        val conversationId = options.chatId?.value?.takeIf { it.isNotBlank() } ?: return
        val requestProvider = options.apiProvider ?: provider.toApiProviderOrNull()
        if (requestProvider == ApiProvider.OPENAI) {
            builder.promptCacheKey(conversationId)
        }
    }

    protected open fun shouldAllowChatCompletionsFallback(requestModelId: String): Boolean = true

    internal open fun buildResponseParams(
        responseWireSegments: List<ResponseWireSegment>,
        requestModelId: String,
        availableTools: List<ToolDefinition>,
        options: GenerationOptions,
    ): ResponseCreateParams? {
        val requestProvider = options.apiProvider ?: provider.toApiProviderOrNull()
        if (requestProvider == ApiProvider.OPENAI) {
            val responseOptions = options.copy(
                apiProvider = ApiProvider.OPENAI,
                modelId = requestModelId,
            )
            val wire = ResponseWireSegmentSupport.resolveForOpenAi(responseWireSegments)
            return OpenAiRequestMapper.mapSessionToResponseParams(
                modelId = requestModelId,
                wire = wire,
                options = responseOptions,
                availableTools = availableTools,
            )
        }
        return null
    }

    protected open fun enablePromptCacheDiagnostics(): Boolean = false

    protected open fun logPromptCacheProviderExtras(context: PromptCacheDiagnosticsContext) {}

    protected open fun logTurnTelemetry(
        row: TurnTelemetry,
        messages: List<ChatCompletionMessageParam>,
        allowToolCall: Boolean,
        toolCalls: List<AgentRawToolCall>,
        appendOnlyClears: Int,
    ) {}

    private fun logPromptCacheDiagnostics(
        sequenceIndex: Int,
        inputTokens: Int?,
        cacheReadInputTokens: Int?,
        messages: List<ChatCompletionMessageParam>,
        allowToolCall: Boolean,
        toolCalls: List<AgentRawToolCall>,
        appendOnlyClears: Int,
        appendOnlyLastClearReason: String?,
        diagnosticsContext: PromptCacheDiagnosticsContext,
        wireJsonBody: String,
        sidecarCapture: PromptCacheSidecarDiagnostics.SidecarWireCapture,
    ) {
        if (!enablePromptCacheDiagnostics()) {
            return
        }
        val stateKey = diagnosticsContext.chatId?.value?.takeIf { it.isNotBlank() } ?: "__no_chat__"
        val currentShape =
            PromptCachePrefixDiagnostics.captureShape(
                systemPrompt = diagnosticsContext.systemPrompt,
                toolNames = diagnosticsContext.toolNames,
                messages = messages,
                frozenSidecarCount = diagnosticsContext.frozenSidecarCount,
                liveSidecarPresent = diagnosticsContext.liveSidecarPresent,
            )
        val currentBody =
            PromptCachePrefixDiagnostics.renderWireBody(
                systemPrompt = diagnosticsContext.systemPrompt,
                toolNames = diagnosticsContext.toolNames,
                messages = messages,
            )
        val previous = promptCacheDiagnosticsState[stateKey]
        val sidecarManifest =
            PromptCacheSidecarDiagnostics.captureFrom(
                frozenOnWire = sidecarCapture.frozenOnWire,
                liveSidecarText = sidecarCapture.liveSidecarText,
                preRetrievalSidecarText = sidecarCapture.preRetrievalSidecarText,
                tailInsertIndex = sidecarCapture.tailInsertIndex,
                mappedBodySize = sidecarCapture.mappedBodySize,
                frozenAfterFreezeCount = sidecarCapture.frozenAfterFreezeCount,
                stableSystemPrompt = diagnosticsContext.systemPrompt,
                messages = messages,
            )
        val sidecarDelta = PromptCacheSidecarDiagnostics.diff(previous?.sidecarManifest, sidecarManifest)
        val systemJsonSpans = PromptCacheSidecarDiagnostics.extractSystemJsonSpans(wireJsonBody)
        loggingPort.debug(
            tag,
            "PROMPT_CACHE_SIDECAR seq=$sequenceIndex chat=$stateKey " +
                PromptCacheSidecarDiagnostics.formatManifest(sidecarManifest),
        )
        sidecarDelta?.let { delta ->
            loggingPort.debug(
                tag,
                "PROMPT_CACHE_SIDECAR_DELTA seq=$sequenceIndex chat=$stateKey " +
                    PromptCacheSidecarDiagnostics.formatDelta(delta),
            )
        }
        loggingPort.debug(
            tag,
            "PROMPT_CACHE_SIDECAR_JSON seq=$sequenceIndex chat=$stateKey " +
                PromptCacheSidecarDiagnostics.formatBlock0(wireJsonBody) +
                " sysSpans=" +
                systemJsonSpans.joinToString("|") { span ->
                    "@${span.roleCharOffset}:${span.contentHash.take(8)}(len=${span.contentLength})"
                },
        )
        previous?.wireJsonBody?.let { previousJson ->
            loggingPort.debug(
                tag,
                "PROMPT_CACHE_SIDECAR_JSON_DELTA seq=$sequenceIndex chat=$stateKey " +
                    PromptCacheSidecarDiagnostics.formatEarlyJsonBreak(previousJson, wireJsonBody) +
                    " sysJsonDelta=" +
                    PromptCacheSidecarDiagnostics.diffSystemJsonSpans(
                        previous = PromptCacheSidecarDiagnostics.extractSystemJsonSpans(previousJson),
                        current = systemJsonSpans,
                    ),
            )
        }
        val comparison =
            PromptCachePrefixDiagnostics.compare(
                previous = previous?.shape,
                current = currentShape,
                previousInputTokens = previous?.inputTokens,
                currentInputTokens = inputTokens,
            )
        previous?.body?.let { previousBody ->
            val breakReport =
                PromptCachePrefixDiagnostics.computePrefixBreak(
                    previousBody = previousBody,
                    newBody = currentBody,
                    windowChars = PromptCachePrefixDiagnostics.PREFIX_BREAK_WINDOW_CHARS,
                )
            loggingPort.debug(
                tag,
                "PROMPT_CACHE_BREAK seq=$sequenceIndex chat=$stateKey " +
                    "match=${breakReport.matchChars}/${breakReport.newChars} (${breakReport.matchPct}%) " +
                    "prevLen=${previousBody.length}",
            )
        }
        previous?.wireJsonBody?.let { previousJson ->
            val jsonBreakReport =
                PromptCachePrefixDiagnostics.computePrefixBreak(
                    previousBody = previousJson,
                    newBody = wireJsonBody,
                    windowChars = PromptCachePrefixDiagnostics.PREFIX_BREAK_WINDOW_CHARS,
                )
            loggingPort.debug(
                tag,
                "PROMPT_CACHE_JSON_BREAK seq=$sequenceIndex chat=$stateKey " +
                    "match=${jsonBreakReport.matchChars}/${jsonBreakReport.newChars} (${jsonBreakReport.matchPct}%) " +
                    "prevLen=${previousJson.length}",
            )
        }
        promptCacheDiagnosticsState[stateKey] =
            PromptCacheDiagnosticsState(
                shape = currentShape,
                inputTokens = inputTokens,
                body = currentBody,
                wireJsonBody = wireJsonBody,
                sidecarManifest = sidecarManifest,
            )
        val cacheRead = cacheReadInputTokens ?: 0
        val input = inputTokens ?: 0
        val hitPct = if (input > 0) (cacheRead * 100) / input else 0
        val wireHead = PromptCachePrefixDiagnostics.formatWireHead(messages)
        val reasons =
            if (comparison.changeReasons.isEmpty()) {
                "none"
            } else {
                comparison.changeReasons.joinToString("+")
            }
        loggingPort.debug(
            tag,
            "PROMPT_CACHE seq=$sequenceIndex chat=$stateKey model=${diagnosticsContext.requestModelId} " +
                "allowToolCall=$allowToolCall toolCalls=${toolCalls.size} " +
                "sessionMsgs=${diagnosticsContext.sessionMessageCount} wireMsgs=${messages.size} " +
                "tools=${currentShape.toolCount} frozenOnWire=${sidecarCapture.frozenOnWire.size} " +
                "frozenAfterFreeze=${sidecarCapture.frozenAfterFreezeCount} " +
                "liveSidecar=${currentShape.liveSidecarPresent} appendOnlyClears=$appendOnlyClears " +
                "appendOnlyLastClear=${appendOnlyLastClearReason ?: "none"} " +
                "input=$input cacheRead=$cacheRead hitPct=$hitPct " +
                "inputDelta=${comparison.inputTokenDelta ?: "n/a"} prefixChanged=${comparison.prefixChanged} " +
                "reasons=$reasons wireHash=${currentShape.wireHash} " +
                "prevWireHash=${comparison.previousWireHash ?: "n/a"} " +
                "systemHash=${currentShape.systemHash} toolsHash=${currentShape.toolsHash} " +
                "wireHead=[$wireHead]",
        )
        logPromptCacheProviderExtras(diagnosticsContext)
    }

    protected open fun normalizeAssistantContentForReplay(
        requestModelId: String,
        content: String,
        options: GenerationOptions,
        hasToolCalls: Boolean,
    ): String {
        if (!options.includeReasoningContentOnRequest || !hasToolCalls) {
            return content
        }
        if (content.isNotBlank()) {
            return content
        }
        return TOOL_REPLAY_PLACEHOLDER_CONTENT
    }

    protected open fun applyAssistantContent(
        assistantBuilder: ChatCompletionAssistantMessageParam.Builder,
        normalizedContent: String,
    ) {
        if (normalizedContent.isBlank()) {
            return
        }
        assistantBuilder.content(normalizedContent)
    }

    private val appendOnlyContexts = mutableMapOf<String, ProviderAppendOnlyContext>()
    private var activeAppendOnlyKey: String? = null

    private data class PromptCacheDiagnosticsState(
        val shape: PromptCachePrefixDiagnostics.PrefixShape,
        val inputTokens: Int?,
        val body: String,
        val wireJsonBody: String,
        val sidecarManifest: PromptCacheSidecarDiagnostics.SidecarManifest,
    )

    private val promptCacheDiagnosticsState = mutableMapOf<String, PromptCacheDiagnosticsState>()

    internal fun appendOnlyContextForTests(): ProviderAppendOnlyContext? = activeAppendOnlyKey?.let(appendOnlyContexts::get)

    override fun sendPrompt(
        prompt: String,
        closeConversation: Boolean,
    ): Flow<InferenceEvent> = error("sendPrompt not supported; all OpenAI-SDK services are wrapped by RustLoopInferenceService")

    override fun sendPrompt(
        prompt: String,
        options: GenerationOptions,
        closeConversation: Boolean,
    ): Flow<InferenceEvent> = error("sendPrompt not supported; all OpenAI-SDK services are wrapped by RustLoopInferenceService")

    override suspend fun setHistory(messages: List<ChatMessage>) {
        resetAppendOnlyForNewPrompt()
    }

    internal fun clearAppendOnlyOnRustCompactionBoundary(revisionAfter: Long? = null) {
        appendOnlyContexts.values.forEach { it.clearOnRustCompactionBoundary(revisionAfter) }
    }

    internal fun resetAppendOnlyForNewPrompt(chatId: ChatId? = null) {
        val key = chatId?.value?.takeIf { it.isNotBlank() } ?: activeAppendOnlyKey
        key?.let { appendOnlyContexts[it]?.markTurnBoundaryForReanchor() }
    }

    override suspend fun closeSession() {
        appendOnlyContexts.values.forEach { it.invalidate() }
        appendOnlyContexts.clear()
        activeAppendOnlyKey = null
        promptCacheDiagnosticsState.clear()
    }

    private fun ensureAppendOnlyContext(chatId: ChatId?): ProviderAppendOnlyContext {
        val key = appendOnlyKey(chatId)
        activeAppendOnlyKey = key
        appendOnlyContexts[key]?.let { return it }
        return ProviderAppendOnlyContextFactory
            .create(
                onLogCleared = { reason ->
                    loggingPort.warning(
                        tag,
                        "Append-only message log cleared: $reason",
                    )
                },
            ).also { appendOnlyContexts[key] = it }
    }

    private fun appendOnlyKey(chatId: ChatId?): String = chatId?.value ?: "__no_chat__"

    private fun captureSidecarWireState(
        appendOnly: ProviderAppendOnlyContext,
        wireSidecar: ResolvedSidecar?,
        livePreRetrievalSidecarText: String?,
        tailInsertIndex: Int,
        mappedBodySize: Int,
    ): PromptCacheSidecarDiagnostics.SidecarWireCapture {
        val frozenOnWire =
            appendOnly.frozenSidecarsForWireReplay().map { snapshot ->
                PromptCacheSidecarDiagnostics.slotFrom(
                    mappedInsertIndex = snapshot.mappedInsertIndex,
                    text = snapshot.text,
                )
            }
        return PromptCacheSidecarDiagnostics.SidecarWireCapture(
            frozenOnWire = frozenOnWire,
            liveSidecarText = wireSidecar?.text,
            preRetrievalSidecarText = livePreRetrievalSidecarText,
            tailInsertIndex = tailInsertIndex,
            mappedBodySize = mappedBodySize,
            frozenAfterFreezeCount = appendOnly.frozenSidecarsForWireReplay().size,
        )
    }

    private fun finalizeSidecarFreeze(
        appendOnly: ProviderAppendOnlyContext,
        wireSidecar: ResolvedSidecar?,
        tailInsertIndex: Int,
        sidecarWireCapture: PromptCacheSidecarDiagnostics.SidecarWireCapture,
    ): PromptCacheSidecarDiagnostics.SidecarWireCapture {
        if (wireSidecar != null) {
            appendOnly.endTurnFreezeSidecar(
                sidecarText = wireSidecar.text,
                markerId = wireSidecar.markerId,
                mappedInsertIndex = tailInsertIndex,
            )
        }
        return sidecarWireCapture.copy(
            frozenAfterFreezeCount = appendOnly.frozenSidecarsForWireReplay().size,
        )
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
            val timing = telemetrySupport?.let { InferenceTurnTiming() }
            val captureContext = telemetrySupport?.captureContext(options)
            val lastUserIndex = sessionMessages.lastNonToolResultUserIndex()
            val imageUris = options.imageUris.take(maxImages)
            val requestModelId = options.modelId ?: modelId
            val useExplicitCacheControl = supportsExplicitCacheControl(requestModelId)
            val cacheControlIndex =
                if (useExplicitCacheControl) {
                    sessionMessages.dropLast(1).indexOfLast { it.role == Role.USER }.takeIf { it >= 0 }
                } else {
                    null
                }
            val mappedSession =
                sessionMessages.toMappedSessionBody(
                    imageUris = imageUris,
                    imageTargetIndex = lastUserIndex,
                    cacheControlIndex = cacheControlIndex,
                    useExplicitCacheControl = useExplicitCacheControl,
                    requestModelId = requestModelId,
                    options = options,
                )
            val mappedResponseSession =
                AgentLoopOpenAiResponseMapper.mapSession(
                    sessionMessages = sessionMessages,
                    imageUris = imageUris,
                    imageTargetIndex = lastUserIndex,
                    loggingPort = loggingPort,
                    tag = tag,
                    modelId = requestModelId,
                    decryptBytes = decryptBytes,
                )
            val mappedBody = mappedSession.params

            val appendOnly = ensureAppendOnlyContext(options.chatId)
            appendOnly.ensureStablePrefix(
                systemPrompt = systemPrompt,
                toolsFingerprint = availableTools.toToolsFingerprint(),
            )
            appendOnly.syncMessages(
                sessionMessages.toAppendOnlySyncMessages(),
                transcriptRevision = options.transcriptRevision,
            )
            val wireSidecar = appendOnly.resolveContextSidecarsForWire(contextSidecars)

            val systemPromptPrepended =
                systemPrompt.isNotBlank() &&
                    mappedBody.none { it.isStableSessionSystemMessage() }
            val stableSystemMessage =
                if (systemPromptPrepended) {
                    ChatCompletionMessageParam.ofSystem(
                        buildSystemPromptMessage(
                            content = systemPrompt,
                            useCacheControl = useExplicitCacheControl,
                        ),
                    )
                } else {
                    null
                }
            val tailInsertIndex =
                resolveTailMappedInsertIndex(
                    sessionMessages = sessionMessages,
                    sessionIndexToMappedIndex = mappedSession.sessionIndexToMappedIndex,
                )
            val responseTailInsertIndex =
                resolveTailMappedInsertIndex(
                    sessionMessages = sessionMessages,
                    sessionIndexToMappedIndex = mappedResponseSession.sessionIndexToMappedIndex,
                )
            val preRetrievalInsertIndex =
                resolvePreRetrievalMappedInsertIndex(
                    sessionMessages = sessionMessages,
                    sessionIndexToMappedIndex = mappedSession.sessionIndexToMappedIndex,
                )
            val responsePreRetrievalInsertIndex =
                resolvePreRetrievalMappedInsertIndex(
                    sessionMessages = sessionMessages,
                    sessionIndexToMappedIndex = mappedResponseSession.sessionIndexToMappedIndex,
                )
            val preRetrievalSidecarText =
                options.volatileTurnContext
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let(PreRetrievalContextSidecar::format)
            val preRetrievalSidecarMarker =
                preRetrievalSidecarText?.let { SidecarMarkerFactory.newMarker(it) }
            if (
                preRetrievalSidecarMarker != null &&
                preRetrievalInsertIndex != null &&
                !appendOnly.hasFrozenPreRetrievalSidecar()
            ) {
                appendOnly.endTurnFreezeSidecar(
                    sidecarText = preRetrievalSidecarText,
                    markerId = preRetrievalSidecarMarker.markerId,
                    mappedInsertIndex = preRetrievalInsertIndex,
                )
            }
            val livePreRetrievalSidecar: ResolvedSidecar? =
                if (
                    appendOnly.hasFrozenPreRetrievalSidecar() ||
                    preRetrievalSidecarMarker == null ||
                    preRetrievalSidecarText == null
                ) {
                    null
                } else {
                    ResolvedSidecar(
                        text = preRetrievalSidecarText,
                        markerId = preRetrievalSidecarMarker.markerId,
                    )
                }
            val livePreRetrievalSidecarText = livePreRetrievalSidecar?.text
            val messages =
                buildList {
                    stableSystemMessage?.let(::add)
                    addAll(
                        OpenAiCompatibleVolatilePlacement.embedSidecarsIntoUserMessages(
                            mappedBody = mappedBody,
                            frozenSidecars = appendOnly.frozenSidecarsForWireReplay(),
                            preRetrievalSidecar = livePreRetrievalSidecar,
                            preRetrievalInsertIndex = preRetrievalInsertIndex,
                            liveSidecar = wireSidecar,
                            tailInsertIndex = tailInsertIndex,
                        ),
                    )
                }
            val responseWireSegments =
                OpenAiCompatibleResponseSidecarPlacement.buildSegmentsWithSidecars(
                    mappedSegments = mappedResponseSession.segments,
                    frozenSidecars =
                        OpenAiCompatibleResponseSidecarPlacement.remapFrozenSidecarsForResponses(
                            frozenSidecars = appendOnly.frozenSidecarsForWireReplay(),
                            chatSessionIndexToMappedIndex = mappedSession.sessionIndexToMappedIndex,
                            responseSessionIndexToMappedIndex = mappedResponseSession.sessionIndexToMappedIndex,
                        ),
                    preRetrievalSidecar = livePreRetrievalSidecar,
                    preRetrievalInsertIndex = responsePreRetrievalInsertIndex,
                    currentSidecar = wireSidecar,
                    tailInsertIndex = responseTailInsertIndex,
                    prependedSystemPrompt = systemPrompt.takeIf { systemPromptPrepended },
                )
            val sidecarWireCapture =
                captureSidecarWireState(
                    appendOnly = appendOnly,
                    wireSidecar = wireSidecar,
                    livePreRetrievalSidecarText = livePreRetrievalSidecarText,
                    tailInsertIndex = tailInsertIndex,
                    mappedBodySize = mappedBody.size,
                )
            val sidecarCaptureForDiagnostics =
                finalizeSidecarFreeze(
                    appendOnly = appendOnly,
                    wireSidecar = wireSidecar,
                    tailInsertIndex = tailInsertIndex,
                    sidecarWireCapture = sidecarWireCapture,
                )

            val parameterSupport = parameterSupport(options = options, requestModelId = requestModelId)

            val builder =
                ChatCompletionCreateParams
                    .builder()
                    .model(requestModelId)
                    .messages(messages)

            val toolsAvailable = availableTools.isNotEmpty() && supportsClientToolsForModel(requestModelId)
            if (toolsAvailable) {
                availableTools.forEach { builder.addTool(it.toChatCompletionTool(strict = useStrictToolSchemas)) }
                builder.parallelToolCalls(false)
                if (shouldIncludeToolChoice(requestModelId, toolsAvailable, options)) {
                    val toolChoice =
                        if (allowToolCall) {
                            ChatCompletionToolChoiceOption.ofAuto(ChatCompletionToolChoiceOption.Auto.AUTO)
                        } else {
                            ChatCompletionToolChoiceOption.ofAuto(ChatCompletionToolChoiceOption.Auto.NONE)
                        }
                    builder.toolChoice(toolChoice)
                }
            }

            if (parameterSupport?.supportsReasoningEffort != false) {
                options.reasoningEffort?.let { builder.reasoningEffort(ReasoningMapper.toSdkEffort(it)) }
            }
            if (!options.temperatureDisabled && parameterSupport?.supportsTemperature != false) {
                options.temperature?.let { builder.temperature(toApiTemperature(it)) }
            }
            if (!options.topPDisabled && parameterSupport?.supportsTopP != false) {
                options.topP?.let { builder.topP(toApiTopP(it)) }
            }
            if (!options.maxTokensDisabled && parameterSupport?.supportsMaxTokens != false) {
                options.safeMaxCompletionTokens()?.let { tokenLimit ->
                    applyMaxOutputTokens(
                        builder = builder,
                        tokenLimit = tokenLimit,
                        requestModelId = requestModelId,
                    )
                }
            }
            applyProviderChatExtras(
                builder = builder,
                requestModelId = requestModelId,
                options = options,
            )
            applyPromptCacheRouting(builder = builder, options = options)

            builder.streamOptions(
                ChatCompletionStreamOptions.builder().includeUsage(true).build(),
            )

            val emitProviderEvent: suspend (InferenceEvent) -> Unit = { event ->
                when (event) {
                    is InferenceEvent.PartialResponse -> {
                        timing?.markFirstOutput()
                        onTextToken(event.chunk)
                    }
                    is InferenceEvent.Thinking -> {
                        timing?.markFirstOutput()
                        onThinkingToken(event.chunk)
                    }
                    else -> {}
                }
            }
            val chatParams = builder.build()
            val response =
                streamResponsesFirst(
                    responseWireSegments = responseWireSegments,
                    requestModelId = requestModelId,
                    availableTools = availableTools,
                    options = options,
                    chatParams = chatParams,
                    emitEvent = emitProviderEvent,
                )

            val toolCalls =
                response.functionCalls.mapIndexed { index, call ->
                    AgentRawToolCall(
                        id = response.providerToolCallIds.getOrElse(index) { "" },
                        name = call.toolName,
                        argumentsJson = call.argumentsJson,
                    )
                }
            val bufferedText = response.assistantMessageText

            val diagnosticsContext =
                PromptCacheDiagnosticsContext(
                    requestModelId = requestModelId,
                    chatId = options.chatId,
                    systemPrompt = systemPrompt,
                    toolNames = availableTools.map { it.name },
                    frozenSidecarCount = sidecarCaptureForDiagnostics.frozenOnWire.size,
                    liveSidecarPresent = !contextSidecars.isNullOrBlank(),
                    sessionMessageCount = sessionMessages.size,
                )
            logPromptCacheDiagnostics(
                sequenceIndex = options.telemetrySequenceIndex,
                inputTokens = response.inputTokens,
                cacheReadInputTokens = response.cacheReadInputTokens,
                messages = messages,
                allowToolCall = allowToolCall,
                toolCalls = toolCalls,
                appendOnlyClears = appendOnly.clearCount,
                appendOnlyLastClearReason = appendOnly.lastClearReason,
                diagnosticsContext = diagnosticsContext,
                wireJsonBody = OpenAiWireJsonSerializer.serializeBody(chatParams._body()),
                sidecarCapture = sidecarCaptureForDiagnostics,
            )

            val telemetry =
                if (telemetrySupport != null && timing != null && captureContext != null) {
                    telemetrySupport
                        .openAiTurnTelemetry(
                            context = captureContext,
                            providerLabel = telemetrySupport.providerLabel(provider),
                            modelId = resolvedModelId,
                            modelLabel = resolvedModelId,
                            timing = timing,
                            inputTokens = response.inputTokens,
                            outputTokens = response.outputTokens,
                            reasoningTokens = response.reasoningTokens,
                            cacheReadInputTokens = response.cacheReadInputTokens,
                            cacheWriteInputTokens = response.cacheWriteInputTokens,
                            costUsd = response.costUsd,
                            savedPricing = options.apiModelPricing,
                        ).also { row ->
                            logTurnTelemetry(
                                row = row,
                                messages = messages,
                                allowToolCall = allowToolCall,
                                toolCalls = toolCalls,
                                appendOnlyClears = appendOnly.clearCount,
                            )
                        }
                } else {
                    null
                }

            return AgentModelTurnResult(
                assistantText = bufferedText.takeIf { it.isNotBlank() },
                toolCalls = toolCalls,
                finishReason =
                    if (toolCalls.isNotEmpty()) {
                        AgentFinishReason.ToolUse
                    } else {
                        response.finishReason
                            ?.let { ProviderFinishReasonMapper.fromOpenAiChatStream(it, bufferedText).finishReason }
                            ?: AgentFinishReason.Stop
                    },
                providerReasoningContent = response.providerReasoningContent,
                telemetry = telemetry,
            ).also {
                telemetryEventPort.emitInferenceExecutionOutcome(
                    startedAtMs = startedAtMs,
                    provider = provider,
                    modelId = resolvedModelId,
                    success = true,
                    tokenCount = response.outputTokens,
                    costUsd = response.costUsd,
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
                provider = provider,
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
                provider = provider,
                modelId = resolvedModelId,
                success = false,
                severity = TelemetrySeverity.WARNING,
                errorMessage = e.message,
                baseUrl = baseUrl,
                loggingPort = loggingPort,
            )
            throw InferenceNetworkException(
                provider = provider,
                message = e.message ?: "Connection error",
                cause = e,
            )
        } catch (e: Exception) {
            telemetryEventPort.emitInferenceExecutionOutcome(
                startedAtMs = startedAtMs,
                provider = provider,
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

    private fun parameterSupport(
        options: GenerationOptions,
        requestModelId: String,
    ): ApiModelParameterSupport? {
        val requestProvider = options.apiProvider ?: provider.toApiProviderOrNull()
        return requestProvider?.let {
            ApiProviderModelPolicy.parameterSupport(
                provider = it,
                modelId = requestModelId,
                reasoningBudget = options.reasoningBudget,
            )
        }
    }

    private suspend fun streamResponsesFirst(
        responseWireSegments: List<ResponseWireSegment>,
        requestModelId: String,
        availableTools: List<ToolDefinition>,
        options: GenerationOptions,
        chatParams: ChatCompletionCreateParams,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ): StreamedOpenAiResponse {
        val responseParams =
            buildResponseParams(
                responseWireSegments = responseWireSegments,
                requestModelId = requestModelId,
                availableTools = availableTools,
                options = options,
            ) ?: return streamChatCompletions(params = chatParams, emitEvent = emitEvent)

        return try {
            streamResponses(
                params = responseParams,
                chatId = options.chatId,
                userMessageId = options.userMessageId,
                assistantMessageId = options.assistantMessageId,
                emitEvent = emitEvent,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (!shouldAllowChatCompletionsFallback(requestModelId)) {
                throw error
            }
            loggingPort.warning(
                tag,
                "Responses API failed; falling back to Chat Completions provider=$provider model=$requestModelId " +
                    "error=${error.message ?: error::class.java.simpleName}",
            )
            streamChatCompletions(params = chatParams, emitEvent = emitEvent)
        }
    }

    // buildResponseParams and chatFallbackAllowed have been refactored into open methods.

    private fun buildSystemPromptMessage(
        content: String,
        useCacheControl: Boolean,
    ): ChatCompletionSystemMessageParam =
        if (useCacheControl) {
            ChatCompletionSystemMessageParam
                .builder()
                .contentOfArrayOfContentParts(
                    listOf(OpenRouterPromptCacheSupport.cachedSystemTextPart(content)),
                ).build()
        } else {
            ChatCompletionSystemMessageParam.builder().content(content).build()
        }

    private data class MappedSessionBody(
        val params: List<ChatCompletionMessageParam>,
        val sessionIndexToMappedIndex: IntArray,
    )

    private fun List<AgentLoopMessage>.toMappedSessionBody(
        imageUris: List<String>,
        imageTargetIndex: Int,
        cacheControlIndex: Int?,
        useExplicitCacheControl: Boolean,
        requestModelId: String,
        options: GenerationOptions,
    ): MappedSessionBody {
        val sessionIndexToMappedIndex = IntArray(size) { -1 }
        val pendingToolCallIds = mutableSetOf<String>()
        val params = mutableListOf<ChatCompletionMessageParam>()
        forEachIndexed { index, message ->
            val attachImages = index == imageTargetIndex && imageUris.isNotEmpty()
            val useCacheControl = (index == cacheControlIndex && !attachImages) ||
                (useExplicitCacheControl && message.role == Role.SYSTEM && !message.isVolatileOrEngineSystemMessage())
            val imageUrisForRow = if (attachImages) imageUris else emptyList()
            val kind = message.classify(attachImages = attachImages, pendingToolCallIds = pendingToolCallIds)
            var keptAssistantToolCallIds: List<String> = emptyList()
            val mappedParam: ChatCompletionMessageParam? =
                when (kind) {
                    is AgentLoopRowKind.SystemPrompt ->
                        wireMapper.systemPrompt(kind.content, useCacheControl)
                    is AgentLoopRowKind.UserText ->
                        wireMapper.userText(kind.content, imageUrisForRow, useCacheControl)
                    is AgentLoopRowKind.EngineInternal ->
                        kind.wireText.takeIf { it.isNotBlank() }?.let(wireMapper::engineInternal)
                    is AgentLoopRowKind.CompactSummary ->
                        wireMapper.compactSummary(kind.content, useCacheControl)
                    is AgentLoopRowKind.ToolResult ->
                        wireMapper.toolResult(kind.toolCallId, kind.content, kind.isOrphan, useCacheControl)
                    is AgentLoopRowKind.AssistantText ->
                        wireMapper.assistantText(
                            content = kind.content,
                            toolCalls = kind.toolCalls,
                            reasoningContent = kind.reasoningContent,
                            useCacheControl = useCacheControl,
                            requestModelId = requestModelId,
                            options = options,
                            messageId = message.id,
                        )?.also { keptAssistantToolCallIds = it.toolCallIds }?.param
                    null -> null
                }
            if (mappedParam != null) {
                sessionIndexToMappedIndex[index] = params.size
                pendingToolCallIds.addAll(keptAssistantToolCallIds)
                params.add(mappedParam)
            }
        }
        return MappedSessionBody(
            params = params,
            sessionIndexToMappedIndex = sessionIndexToMappedIndex,
        )
    }

    /**
     * Live tail anchor: last session message that maps to provider history, excluding engine-internal
     * payloads (tool budget, nudges) that would shift the sidecar away from the tool-result tail.
     */
    private fun resolvePreRetrievalMappedInsertIndex(
        sessionMessages: List<AgentLoopMessage>,
        sessionIndexToMappedIndex: IntArray,
    ): Int? {
        val userSessionIndex =
            sessionMessages.indexOfLast { message ->
                message.role == Role.USER && !message.metadataJson.isToolCallMetadata()
            }
        if (userSessionIndex < 0) return null
        return sessionIndexToMappedIndex.getOrNull(userSessionIndex)?.takeIf { it >= 0 }
    }

    private fun resolveTailMappedInsertIndex(
        sessionMessages: List<AgentLoopMessage>,
        sessionIndexToMappedIndex: IntArray,
    ): Int {
        if (sessionMessages.isEmpty()) return 0
        val anchorSessionIndex =
            sessionMessages.indices.lastOrNull { index ->
                !EngineInternalMessageMapper.isEngineInternalMessage(sessionMessages[index].metadataJson)
            } ?: 0
        val mappedIndex = sessionIndexToMappedIndex.getOrNull(anchorSessionIndex) ?: -1
        if (mappedIndex >= 0) {
            val isToolResult = sessionMessages.getOrNull(anchorSessionIndex)?.metadataJson?.isToolCallMetadata() == true
            return OpenAiCompatibleVolatilePlacement.tailMappedInsertIndex(
                mappedBodySize = mappedIndex + 1,
                isToolResult = isToolResult,
            )
        }
        val lastMappedIndex = sessionIndexToMappedIndex.lastOrNull { it >= 0 } ?: -1
        val lastMappedSessionIndex = sessionIndexToMappedIndex.indexOfLast { it == lastMappedIndex }
        val isToolResult = if (lastMappedSessionIndex >= 0) {
            sessionMessages.getOrNull(lastMappedSessionIndex)?.metadataJson?.isToolCallMetadata() == true
        } else {
            false
        }
        return OpenAiCompatibleVolatilePlacement.tailMappedInsertIndex(
            mappedBodySize = (lastMappedIndex + 1).coerceAtLeast(0),
            isToolResult = isToolResult,
        )
    }


    /**
     * True for real transcript system rows, not volatile sidecars or engine-internal system rows
     * (budget, compaction summary) that must not suppress the stable system prompt prepend.
     */
    private fun ChatCompletionMessageParam.isStableSessionSystemMessage(): Boolean = isSystem() && !isVolatileOrEngineSystemMessage()

    private fun ChatCompletionMessageParam.isVolatileOrEngineSystemMessage(): Boolean {
        if (!isSystem()) return false
        val text = asSystem().contentOrThrow().asText()
        // formatForProviderWire collapses _agent payloads to ""; a real stable session
        // system message is never blank. Treat blank as volatile so it cannot suppress
        // the stable system-prompt prepend (which would drop the system message off the
        // wire and break prefix-based prompt caching on tool-result sub-turns).
        return text.isBlank() ||
            PreRetrievalContextSidecar.isSidecarText(text) ||
            text.startsWith("State ledger JSON:") ||
            text.startsWith("Tool context index JSON:") ||
            text.startsWith("File context index JSON:") ||
            EngineInternalMessageMapper.isEngineInternalWireText(text) ||
            text.startsWith("[Conversation summary]")
    }

    private fun AgentLoopMessage.isVolatileOrEngineSystemMessage(): Boolean {
        if (role != Role.SYSTEM) return false
        // formatForProviderWire collapses _agent payloads to ""; a real stable session
        // system message is never blank. Treat blank as volatile so it cannot suppress
        // the stable system-prompt prepend.
        return content.isBlank() ||
            PreRetrievalContextSidecar.isSidecarText(content) ||
            content.startsWith("State ledger JSON:") ||
            content.startsWith("Tool context index JSON:") ||
            content.startsWith("File context index JSON:") ||
            EngineInternalMessageMapper.isEngineInternalWireText(content) ||
            content.startsWith("[Conversation summary]")
    }

    private fun String.isToolCallMetadata(): Boolean =
        toMetadataJsonObject()?.get("call_id")?.jsonPrimitive?.contentOrNull != null

    private val turnStream by lazy {
        OpenAiSdkTurnStream(
            client = client,
            modelId = modelId,
            provider = provider,
            modelType = modelType,
            baseUrl = baseUrl,
            loggingPort = loggingPort,
            tag = tag,
        )
    }

    protected open suspend fun streamChatCompletions(
        params: ChatCompletionCreateParams,
        chatId: ChatId? = null,
        userMessageId: MessageId? = null,
        assistantMessageId: MessageId? = null,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ): StreamedOpenAiResponse =
        turnStream.streamChatCompletions(params, chatId, userMessageId, assistantMessageId, emitEvent)

    protected open suspend fun streamResponses(
        params: ResponseCreateParams,
        chatId: ChatId? = null,
        userMessageId: MessageId? = null,
        assistantMessageId: MessageId? = null,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ): StreamedOpenAiResponse =
        turnStream.streamResponses(params, chatId, userMessageId, assistantMessageId, emitEvent)

    protected fun describeException(e: Exception): String = turnStream.describeException(e)

    protected fun truncateForLogs(value: String): String = sharedTruncateForLogs(value)

    private fun String.toApiProviderOrNull(): ApiProvider? =
        ApiProvider.entries.firstOrNull { apiProvider -> apiProvider.name.equals(this, ignoreCase = true) }

    private fun GenerationOptions.safeMaxCompletionTokens(): Int? {
        val configuredMaxTokens = maxTokens ?: return null
        val configuredContextWindow = contextWindow
        if (configuredContextWindow != null && configuredMaxTokens >= configuredContextWindow) {
            return null
        }
        return configuredMaxTokens
    }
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
