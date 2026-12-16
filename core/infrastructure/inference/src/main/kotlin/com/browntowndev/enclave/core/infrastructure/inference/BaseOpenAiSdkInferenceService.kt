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
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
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
import com.browntowndev.enclave.core.infrastructure.inference.openai.OpenAiResponseStreamHandler
import com.browntowndev.enclave.core.infrastructure.inference.openai.OpenAiStreamUsageAccumulator
import com.browntowndev.enclave.core.infrastructure.inference.openai.OpenAiWireJsonSerializer
import com.browntowndev.enclave.core.infrastructure.inference.openai.PreRetrievalContextSidecar
import com.browntowndev.enclave.core.infrastructure.inference.openai.StreamState
import com.browntowndev.enclave.core.infrastructure.inference.openai.StreamedOpenAiResponse
import com.browntowndev.enclave.core.infrastructure.inference.openai.accumulateOpenAiStreamUsage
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
import com.openai.errors.OpenAIServiceException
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.math.BigDecimal
import java.util.Optional
import java.util.concurrent.CopyOnWriteArrayList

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
        val requestProvider = options.apiProvider ?: provider.toOpenAiApiProviderOrNull()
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
        val requestProvider = options.apiProvider ?: provider.toOpenAiApiProviderOrNull()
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

    private val turnHost =
        object : OpenAiSdkTurnHost {
            override val client get() = this@BaseOpenAiSdkInferenceService.client
            override val modelId get() = this@BaseOpenAiSdkInferenceService.modelId
            override val provider get() = this@BaseOpenAiSdkInferenceService.provider
            override val modelType get() = this@BaseOpenAiSdkInferenceService.modelType
            override val baseUrl get() = this@BaseOpenAiSdkInferenceService.baseUrl
            override val loggingPort get() = this@BaseOpenAiSdkInferenceService.loggingPort
            override val tag get() = this@BaseOpenAiSdkInferenceService.tag
            override val maxImages get() = this@BaseOpenAiSdkInferenceService.maxImages
            override val useStrictToolSchemas get() = this@BaseOpenAiSdkInferenceService.useStrictToolSchemas
            override val decryptBytes get() = this@BaseOpenAiSdkInferenceService.decryptBytes
            override val telemetrySupport get() = this@BaseOpenAiSdkInferenceService.telemetrySupport
            override val telemetryEventPort get() = this@BaseOpenAiSdkInferenceService.telemetryEventPort
            override val wireMapper get() = this@BaseOpenAiSdkInferenceService.wireMapper

            override fun supportsExplicitCacheControl(requestModelId: String) =
                this@BaseOpenAiSdkInferenceService.supportsExplicitCacheControl(requestModelId)

            override fun supportsClientToolsForModel(requestModelId: String) =
                this@BaseOpenAiSdkInferenceService.supportsClientToolsForModel(requestModelId)

            override fun shouldIncludeToolChoice(
                requestModelId: String,
                toolsAvailable: Boolean,
                options: GenerationOptions,
            ) = this@BaseOpenAiSdkInferenceService.shouldIncludeToolChoice(requestModelId, toolsAvailable, options)

            override fun toApiTemperature(value: Float) = this@BaseOpenAiSdkInferenceService.toApiTemperature(value)

            override fun toApiTopP(value: Float) = this@BaseOpenAiSdkInferenceService.toApiTopP(value)

            override fun applyMaxOutputTokens(
                builder: ChatCompletionCreateParams.Builder,
                tokenLimit: Int,
                requestModelId: String,
            ) = this@BaseOpenAiSdkInferenceService.applyMaxOutputTokens(builder, tokenLimit, requestModelId)

            override fun applyProviderChatExtras(
                builder: ChatCompletionCreateParams.Builder,
                requestModelId: String,
                options: GenerationOptions,
            ) = this@BaseOpenAiSdkInferenceService.applyProviderChatExtras(builder, requestModelId, options)

            override fun applyPromptCacheRouting(
                builder: ChatCompletionCreateParams.Builder,
                options: GenerationOptions,
            ) = this@BaseOpenAiSdkInferenceService.applyPromptCacheRouting(builder, options)

            override fun buildResponseParams(
                responseWireSegments: List<ResponseWireSegment>,
                requestModelId: String,
                availableTools: List<ToolDefinition>,
                options: GenerationOptions,
            ) = this@BaseOpenAiSdkInferenceService.buildResponseParams(
                responseWireSegments,
                requestModelId,
                availableTools,
                options,
            )

            override fun shouldAllowChatCompletionsFallback(requestModelId: String) =
                this@BaseOpenAiSdkInferenceService.shouldAllowChatCompletionsFallback(requestModelId)

            override fun logTurnTelemetry(
                row: TurnTelemetry,
                messages: List<ChatCompletionMessageParam>,
                allowToolCall: Boolean,
                toolCalls: List<AgentRawToolCall>,
                appendOnlyClears: Int,
            ) = this@BaseOpenAiSdkInferenceService.logTurnTelemetry(
                row,
                messages,
                allowToolCall,
                toolCalls,
                appendOnlyClears,
            )

            override fun enablePromptCacheDiagnostics() = this@BaseOpenAiSdkInferenceService.enablePromptCacheDiagnostics()

            override fun logPromptCacheProviderExtras(context: PromptCacheDiagnosticsContext) {
                this@BaseOpenAiSdkInferenceService.logPromptCacheProviderExtras(context)
            }

            override suspend fun streamChatCompletions(
                params: ChatCompletionCreateParams,
                chatId: ChatId?,
                userMessageId: MessageId?,
                assistantMessageId: MessageId?,
                emitEvent: suspend (InferenceEvent) -> Unit,
            ) = this@BaseOpenAiSdkInferenceService.streamChatCompletions(
                params,
                chatId,
                userMessageId,
                assistantMessageId,
                emitEvent,
            )

            override suspend fun streamResponses(
                params: ResponseCreateParams,
                chatId: ChatId?,
                userMessageId: MessageId?,
                assistantMessageId: MessageId?,
                emitEvent: suspend (InferenceEvent) -> Unit,
            ) = this@BaseOpenAiSdkInferenceService.streamResponses(
                params,
                chatId,
                userMessageId,
                assistantMessageId,
                emitEvent,
            )
        }

    private val appendOnlySession = OpenAiAppendOnlySession(turnHost)
    private val promptCacheLog = OpenAiPromptCacheLog(turnHost)
    private val chatRequestAssembler = OpenAiChatRequestAssembler(turnHost, appendOnlySession)
    private val turnStream = OpenAiSdkTurnStream(turnHost)
    private val singleTurn =
        OpenAiSdkSingleTurn(
            host = turnHost,
            promptCache = promptCacheLog,
            assembler = chatRequestAssembler,
        )

    internal fun appendOnlyContextForTests(): ProviderAppendOnlyContext? = appendOnlySession.appendOnlyContextForTests()

    internal fun clearAppendOnlyOnRustCompactionBoundary(revisionAfter: Long? = null) {
        appendOnlySession.clearOnRustCompactionBoundary(revisionAfter)
    }

    internal fun resetAppendOnlyForNewPrompt(chatId: ChatId? = null) {
        appendOnlySession.resetForNewPrompt(chatId)
    }

    override suspend fun closeSession() {
        appendOnlySession.close()
        promptCacheLog.clear()
    }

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
    ): AgentModelTurnResult =
        singleTurn.completeSingleTurn(
            sessionMessages,
            systemPrompt,
            contextSidecars,
            availableTools,
            allowToolCall,
            onTextToken,
            onThinkingToken,
            options,
            onLifecycleEvent,
        )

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
