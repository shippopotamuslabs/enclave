package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.inference.appendonly.ResolvedSidecar
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.ApiModelParameterSupport
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.OpenAiCompatibleVolatilePlacement
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ProviderAppendOnlyContext
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.SidecarWireCapture
import com.openai.models.chat.completions.ChatCompletionCreateParams
import com.openai.models.chat.completions.ChatCompletionMessageParam
import com.openai.models.chat.completions.ChatCompletionStreamOptions
import com.openai.models.chat.completions.ChatCompletionToolChoiceOption

internal data class PreparedOpenAiChatTurn(
    val messages: List<ChatCompletionMessageParam>,
    val responseWireSegments: List<ResponseWireSegment>,
    val chatParams: ChatCompletionCreateParams,
    val sidecarCaptureForDiagnostics: SidecarWireCapture,
    val appendOnlyClears: Int,
    val appendOnlyLastClearReason: String?,
    val requestModelId: String,
)

/**
 * Builds one OpenAI chat-completions request from the agent-loop transcript, delegating
 * wire-session mapping to [OpenAiWireSessionMapper] and append-only/sidecar bookkeeping
 * to [OpenAiAppendOnlyBookkeeper].
 */
internal class OpenAiChatRequestAssembler(
    private val paramsHost: OpenAiChatParamsHost,
    wireMappingHost: OpenAiWireMappingHost,
    appendOnlySession: OpenAiAppendOnlySession,
) {
    private val provider get() = paramsHost.provider
    private val useStrictToolSchemas get() = paramsHost.useStrictToolSchemas

    private val wireSessionMapper = OpenAiWireSessionMapper(wireMappingHost)
    private val appendOnlyBookkeeper = OpenAiAppendOnlyBookkeeper(appendOnlySession)

    fun prepare(
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        contextSidecars: String?,
        availableTools: List<ToolDefinition>,
        allowToolCall: Boolean,
        options: GenerationOptions,
    ): PreparedOpenAiChatTurn {
        val mapped =
            wireSessionMapper.map(
                sessionMessages = sessionMessages,
                options = options,
            )
        val appendOnlySync =
            appendOnlyBookkeeper.sync(
                sessionMessages = sessionMessages,
                systemPrompt = systemPrompt,
                availableTools = availableTools,
                options = options,
                contextSidecars = contextSidecars,
            )
        val appendOnly = appendOnlySync.appendOnly
        val stableSystem =
            wireSessionMapper.stableSystemPrepend(
                systemPrompt = systemPrompt,
                mapped = mapped,
            )
        val insertIndices =
            appendOnlyBookkeeper.resolveInsertIndices(
                sessionMessages = sessionMessages,
                chatSessionIndexToMappedIndex = mapped.chatBody.sessionIndexToMappedIndex,
                responseSessionIndexToMappedIndex = mapped.responseBody.sessionIndexToMappedIndex,
            )
        val livePreRetrievalSidecar =
            appendOnlyBookkeeper.freezePreRetrievalSidecar(
                appendOnly = appendOnly,
                options = options,
                preRetrievalInsertIndex = insertIndices.preRetrieval,
            )
        val messages =
            assembleMessages(
                stableSystemMessage = stableSystem.message,
                mapped = mapped,
                appendOnly = appendOnly,
                livePreRetrievalSidecar = livePreRetrievalSidecar,
                wireSidecar = appendOnlySync.wireSidecar,
                insertIndices = insertIndices,
            )
        val responseWireSegments =
            buildResponseWireSegments(
                mapped = mapped,
                appendOnly = appendOnly,
                livePreRetrievalSidecar = livePreRetrievalSidecar,
                wireSidecar = appendOnlySync.wireSidecar,
                insertIndices = insertIndices,
                systemPrompt = systemPrompt,
                systemPromptPrepended = stableSystem.prepended,
            )
        val sidecarWireCapture =
            appendOnlyBookkeeper.captureWireState(
                appendOnly = appendOnly,
                wireSidecar = appendOnlySync.wireSidecar,
                livePreRetrievalSidecarText = livePreRetrievalSidecar?.text,
                tailInsertIndex = insertIndices.tail,
                mappedBodySize = mapped.chatBody.params.size,
            )
        val sidecarCaptureForDiagnostics =
            appendOnlyBookkeeper.finalizeSidecarFreeze(
                appendOnly = appendOnly,
                wireSidecar = appendOnlySync.wireSidecar,
                tailInsertIndex = insertIndices.tail,
                sidecarWireCapture = sidecarWireCapture,
            )
        val chatParams =
            buildChatParams(
                messages = messages,
                availableTools = availableTools,
                allowToolCall = allowToolCall,
                options = options,
                requestModelId = mapped.requestModelId,
            )
        return PreparedOpenAiChatTurn(
            messages = messages,
            responseWireSegments = responseWireSegments,
            chatParams = chatParams,
            sidecarCaptureForDiagnostics = sidecarCaptureForDiagnostics,
            appendOnlyClears = appendOnly.clearCount,
            appendOnlyLastClearReason = appendOnly.lastClearReason,
            requestModelId = mapped.requestModelId,
        )
    }

    private fun assembleMessages(
        stableSystemMessage: ChatCompletionMessageParam?,
        mapped: MappedSessionBodies,
        appendOnly: ProviderAppendOnlyContext,
        livePreRetrievalSidecar: ResolvedSidecar?,
        wireSidecar: ResolvedSidecar?,
        insertIndices: InsertIndices,
    ): List<ChatCompletionMessageParam> =
        buildList {
            stableSystemMessage?.let(::add)
            addAll(
                OpenAiCompatibleVolatilePlacement.embedSidecarsIntoUserMessages(
                    mappedBody = mapped.chatBody.params,
                    frozenSidecars = appendOnly.frozenSidecarsForWireReplay(),
                    preRetrievalSidecar = livePreRetrievalSidecar,
                    preRetrievalInsertIndex = insertIndices.preRetrieval,
                    liveSidecar = wireSidecar,
                    tailInsertIndex = insertIndices.tail,
                ),
            )
        }

    private fun buildResponseWireSegments(
        mapped: MappedSessionBodies,
        appendOnly: ProviderAppendOnlyContext,
        livePreRetrievalSidecar: ResolvedSidecar?,
        wireSidecar: ResolvedSidecar?,
        insertIndices: InsertIndices,
        systemPrompt: String,
        systemPromptPrepended: Boolean,
    ): List<ResponseWireSegment> =
        OpenAiCompatibleResponseSidecarPlacement.buildSegmentsWithSidecars(
            mappedSegments = mapped.responseBody.segments,
            frozenSidecars =
                OpenAiCompatibleResponseSidecarPlacement.remapFrozenSidecarsForResponses(
                    frozenSidecars = appendOnly.frozenSidecarsForWireReplay(),
                    chatSessionIndexToMappedIndex = mapped.chatBody.sessionIndexToMappedIndex,
                    responseSessionIndexToMappedIndex = mapped.responseBody.sessionIndexToMappedIndex,
                ),
            preRetrievalSidecar = livePreRetrievalSidecar,
            preRetrievalInsertIndex = insertIndices.responsePreRetrieval,
            currentSidecar = wireSidecar,
            tailInsertIndex = insertIndices.responseTail,
            prependedSystemPrompt = systemPrompt.takeIf { systemPromptPrepended },
        )

    /** Builder assembly: tools, sampling parameters, provider extras, and cache routing. */
    private fun buildChatParams(
        messages: List<ChatCompletionMessageParam>,
        availableTools: List<ToolDefinition>,
        allowToolCall: Boolean,
        options: GenerationOptions,
        requestModelId: String,
    ): ChatCompletionCreateParams {
        val parameterSupport = parameterSupport(options = options, requestModelId = requestModelId)

        val builder =
            ChatCompletionCreateParams
                .builder()
                .model(requestModelId)
                .messages(messages)

        applyChatTools(
            builder = builder,
            availableTools = availableTools,
            allowToolCall = allowToolCall,
            options = options,
            requestModelId = requestModelId,
        )
        applyReasoningEffort(builder = builder, options = options, parameterSupport = parameterSupport)
        applyTemperature(builder = builder, options = options, parameterSupport = parameterSupport)
        applyTopP(builder = builder, options = options, parameterSupport = parameterSupport)
        applyMaxTokens(
            builder = builder,
            options = options,
            parameterSupport = parameterSupport,
            requestModelId = requestModelId,
        )
        paramsHost.applyProviderChatExtras(
            builder = builder,
            requestModelId = requestModelId,
            options = options,
        )
        paramsHost.applyPromptCacheRouting(builder = builder, options = options)

        builder.streamOptions(
            ChatCompletionStreamOptions.builder().includeUsage(true).build(),
        )
        return builder.build()
    }

    private fun applyChatTools(
        builder: ChatCompletionCreateParams.Builder,
        availableTools: List<ToolDefinition>,
        allowToolCall: Boolean,
        options: GenerationOptions,
        requestModelId: String,
    ) {
        val toolsAvailable = availableTools.isNotEmpty() && paramsHost.supportsClientToolsForModel(requestModelId)
        if (!toolsAvailable) return
        availableTools.forEach { builder.addTool(it.toChatCompletionTool(strict = useStrictToolSchemas)) }
        builder.parallelToolCalls(false)
        if (paramsHost.shouldIncludeToolChoice(requestModelId, toolsAvailable, options)) {
            builder.toolChoice(chatToolChoice(allowToolCall))
        }
    }

    private fun chatToolChoice(allowToolCall: Boolean): ChatCompletionToolChoiceOption =
        if (allowToolCall) {
            ChatCompletionToolChoiceOption.ofAuto(ChatCompletionToolChoiceOption.Auto.AUTO)
        } else {
            ChatCompletionToolChoiceOption.ofAuto(ChatCompletionToolChoiceOption.Auto.NONE)
        }

    private fun applyReasoningEffort(
        builder: ChatCompletionCreateParams.Builder,
        options: GenerationOptions,
        parameterSupport: ApiModelParameterSupport?,
    ) {
        if (parameterSupport?.supportsReasoningEffort != false) {
            options.reasoningEffort?.let { builder.reasoningEffort(ReasoningMapper.toSdkEffort(it)) }
        }
    }

    private fun applyTemperature(
        builder: ChatCompletionCreateParams.Builder,
        options: GenerationOptions,
        parameterSupport: ApiModelParameterSupport?,
    ) {
        if (!options.temperatureDisabled && parameterSupport?.supportsTemperature != false) {
            options.temperature?.let { builder.temperature(paramsHost.toApiTemperature(it)) }
        }
    }

    private fun applyTopP(
        builder: ChatCompletionCreateParams.Builder,
        options: GenerationOptions,
        parameterSupport: ApiModelParameterSupport?,
    ) {
        if (!options.topPDisabled && parameterSupport?.supportsTopP != false) {
            options.topP?.let { builder.topP(paramsHost.toApiTopP(it)) }
        }
    }

    private fun applyMaxTokens(
        builder: ChatCompletionCreateParams.Builder,
        options: GenerationOptions,
        parameterSupport: ApiModelParameterSupport?,
        requestModelId: String,
    ) {
        if (!options.maxTokensDisabled && parameterSupport?.supportsMaxTokens != false) {
            options.safeMaxCompletionTokens()?.let { tokenLimit ->
                paramsHost.applyMaxOutputTokens(
                    builder = builder,
                    tokenLimit = tokenLimit,
                    requestModelId = requestModelId,
                )
            }
        }
    }

    private fun parameterSupport(
        options: GenerationOptions,
        requestModelId: String,
    ): ApiModelParameterSupport? {
        val requestProvider = options.resolveApiProvider(provider)
        return requestProvider?.let {
            ApiProviderModelPolicy.parameterSupport(
                provider = it,
                modelId = requestModelId,
                reasoningBudget = options.reasoningBudget,
            )
        }
    }

    private fun GenerationOptions.safeMaxCompletionTokens(): Int? {
        val configuredMaxTokens = maxTokens ?: return null
        val configuredContextWindow = contextWindow
        if (configuredContextWindow != null && configuredMaxTokens >= configuredContextWindow) {
            return null
        }
        return configuredMaxTokens
    }
}
