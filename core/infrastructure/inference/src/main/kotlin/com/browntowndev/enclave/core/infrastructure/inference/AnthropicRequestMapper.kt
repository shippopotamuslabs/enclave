package com.browntowndev.enclave.core.infrastructure.inference

import com.anthropic.core.JsonValue
import com.anthropic.models.messages.CacheControlEphemeral
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.MessageParam
import com.anthropic.models.messages.TextBlockParam
import com.anthropic.models.messages.ThinkingConfigEnabled
import com.anthropic.models.messages.Tool
import com.anthropic.models.messages.ToolChoice
import com.anthropic.models.messages.ToolChoiceNone
import com.browntowndev.enclave.core.infrastructure.inference.JsonSchemaWireSupport.toAnthropicJsonValue
import com.browntowndev.enclave.core.infrastructure.inference.JsonSchemaWireSupport.toWireMap
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ProviderAppendOnlyContext
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.SessionIndexVolatilePlacement
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.SidecarUserContentEmbedder
import com.browntowndev.enclave.core.infrastructure.inference.wire.AgentLoopRowKind
import com.browntowndev.enclave.core.infrastructure.inference.wire.AnthropicWireMessageMapper
import com.browntowndev.enclave.core.infrastructure.inference.wire.classify
import com.browntowndev.enclave.core.infrastructure.inference.wire.lastNonToolResultUserIndex
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.appendonly.ResolvedSidecar
import kotlinx.serialization.json.JsonObject

/**
 * Anthropic Messages request builder for the Rust agent-loop path. Mirrors
 * `OpenAiRequestMapper.mapSessionToResponseParams`: takes the session transcript + stable
 * prefix + tools + sampler options and emits the provider's native request type.
 *
 * Extracted from `AnthropicInferenceServiceImpl.completeSingleTurn` so the full request
 * assembly is testable without an SDK client, matching the symmetry the OpenAI/xAI mappers
 * already provide.
 */
@Suppress("MagicNumber")
internal object AnthropicRequestMapper {
    private const val DEFAULT_MAX_TOKENS = 4096L

    /**
     * Builds a [MessageCreateParams] for one agent-loop turn.
     *
     * @param toolInputProperties parses a tool-call arguments JSON string into the Anthropic SDK
     *   input map; supplied by the service so the stream-decode and replay paths share one parser.
     * @param wireSidecar the live volatile sidecar resolved by the append-only context, or null.
     */
    fun mapSessionToMessageParams(
        modelId: String,
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        availableTools: List<ToolDefinition>,
        allowToolCall: Boolean,
        options: GenerationOptions,
        appendOnly: ProviderAppendOnlyContext,
        wireSidecar: ResolvedSidecar?,
        toolInputProperties: (String) -> Map<String, JsonValue>,
        decryptBytes: ((ByteArray) -> ByteArray?)? = null,
    ): MessageCreateParams {
        val requestModelId = options.modelId ?: modelId
        val lastUserIndex = sessionMessages.lastNonToolResultUserIndex()
        val imageUris = options.imageUris.take(20)
        val builder =
            MessageCreateParams
                .builder()
                .model(requestModelId)

        val thinkingSetup = resolveThinkingSetup(options)
        thinkingSetup.thinkingConfig?.let { builder.thinking(it) }
        builder.maxTokens(thinkingSetup.maxTokens)

        val useCaching = AnthropicPromptCacheSupport.supportsPromptCaching(requestModelId)
        val stableTailIndex = AnthropicPromptCacheSupport.stableHistoryTailIndex(sessionMessages)

        resolveSystemBlocks(systemPrompt = systemPrompt, useCaching = useCaching)?.let {
            builder.systemOfTextBlockParams(it)
        }

        val liveSidecarInsertIndex = lastUserIndex.coerceAtLeast(0)
        val wireMapper = AnthropicWireMessageMapper(toolInputProperties = toolInputProperties, decryptBytes = decryptBytes)
        val pendingToolCallIds = mutableSetOf<String>()
        sessionMessages.forEachIndexed { index, msg ->
            val attachCacheBreakpoint =
                useCaching &&
                    AnthropicPromptCacheSupport.shouldAttachMessageCacheBreakpoint(index, stableTailIndex)
            val embeddedContent = embedIndexSidecars(
                index = index,
                baseContent = msg.content,
                appendOnly = appendOnly,
                wireSidecar = wireSidecar,
                liveSidecarInsertIndex = liveSidecarInsertIndex,
            )
            val kind = msg.classify(
                attachImages = index == lastUserIndex && imageUris.isNotEmpty(),
                pendingToolCallIds = pendingToolCallIds,
            )
            val mapped: MessageParam? =
                mapSessionMessage(
                    kind = kind,
                    embeddedContent = embeddedContent,
                    imageUris = imageUris,
                    attachCacheBreakpoint = attachCacheBreakpoint,
                    wireMapper = wireMapper,
                )
            mapped?.let { builder.addMessage(it) }
            pendingToolCallIds.addAll(
                pendingToolCallIdsToRecord(kind = kind, mapped = mapped),
            )
        }

        val toolsSetup =
            resolveTools(
                availableTools = availableTools,
                useCaching = useCaching,
                allowToolCall = allowToolCall,
            )
        toolsSetup.tools.forEach { builder.addTool(it) }
        if (toolsSetup.includeNoneToolChoice) {
            builder.toolChoice(ToolChoice.ofNone(ToolChoiceNone.builder().build()))
        }
        return builder.build()
    }

    private data class ThinkingSetup(
        val maxTokens: Long,
        val thinkingConfig: ThinkingConfigEnabled?,
    )

    private data class ToolsSetup(
        val tools: List<Tool>,
        val includeNoneToolChoice: Boolean,
    )

    private fun resolveThinkingSetup(options: GenerationOptions): ThinkingSetup {
        var maxTokens = resolveMaxTokens(options)
        val thinkingBudget = resolveThinkingBudget(options)
        if (thinkingBudget == null) {
            return ThinkingSetup(maxTokens = maxTokens, thinkingConfig = null)
        }
        if (maxTokens <= thinkingBudget) {
            // Thinking tokens count against max_tokens; +1 would leave a single token for the
            // visible answer and the turn would end mid-thought with stop_reason=max_tokens.
            maxTokens = thinkingBudget + DEFAULT_MAX_TOKENS
        }
        val clampedBudget = thinkingBudget.coerceAtMost(maxTokens - 1)
        val thinkingConfig =
            ThinkingConfigEnabled
                .builder()
                .budgetTokens(clampedBudget)
                .build()
        return ThinkingSetup(maxTokens = maxTokens, thinkingConfig = thinkingConfig)
    }

    private fun resolveMaxTokens(options: GenerationOptions): Long =
        if (!options.maxTokensDisabled) {
            options.maxTokens?.toLong() ?: DEFAULT_MAX_TOKENS
        } else {
            DEFAULT_MAX_TOKENS
        }

    private fun resolveSystemBlocks(
        systemPrompt: String,
        useCaching: Boolean,
    ): List<TextBlockParam>? {
        if (systemPrompt.isBlank()) return null
        val systemBlockBuilder = TextBlockParam.builder().text(systemPrompt)
        if (useCaching) {
            systemBlockBuilder.cacheControl(AnthropicPromptCacheSupport.ephemeralCacheControl())
        }
        return listOf(systemBlockBuilder.build())
    }

    private fun resolveTools(
        availableTools: List<ToolDefinition>,
        useCaching: Boolean,
        allowToolCall: Boolean,
    ): ToolsSetup {
        if (availableTools.isEmpty()) {
            return ToolsSetup(tools = emptyList(), includeNoneToolChoice = false)
        }
        val tools =
            availableTools.mapIndexed { idx, toolDef ->
                val isLast = idx == availableTools.size - 1
                val cacheControl =
                    if (useCaching && isLast) {
                        AnthropicPromptCacheSupport.ephemeralCacheControl()
                    } else {
                        null
                    }
                toolDef.toAnthropicTool(cacheControl)
            }
        return ToolsSetup(tools = tools, includeNoneToolChoice = !allowToolCall)
    }

    private fun mapSessionMessage(
        kind: AgentLoopRowKind?,
        embeddedContent: String,
        imageUris: List<String>,
        attachCacheBreakpoint: Boolean,
        wireMapper: AnthropicWireMessageMapper,
    ): MessageParam? =
        when (kind) {
            is AgentLoopRowKind.SystemPrompt -> null // systemPrompt set on the builder above
            is AgentLoopRowKind.UserText ->
                wireMapper.userText(
                    content = embeddedContent,
                    imageUris = if (kind.attachImages) imageUris else emptyList(),
                    useCacheControl = attachCacheBreakpoint,
                )
            is AgentLoopRowKind.EngineInternal ->
                wireMapper.engineInternal(kind.wireText, useCacheControl = attachCacheBreakpoint)
            is AgentLoopRowKind.CompactSummary ->
                wireMapper.compactSummary(embeddedContent, attachCacheBreakpoint)
            is AgentLoopRowKind.ToolResult ->
                wireMapper.toolResult(
                    toolCallId = kind.toolCallId,
                    content = embeddedContent,
                    isOrphan = kind.isOrphan,
                    useCacheControl = attachCacheBreakpoint,
                )
            is AgentLoopRowKind.AssistantText ->
                wireMapper.assistantText(
                    content = embeddedContent,
                    toolCalls = kind.toolCalls,
                    reasoningContent = kind.reasoningContent,
                    useCacheControl = attachCacheBreakpoint,
                )
            null -> null
        }

    private fun pendingToolCallIdsToRecord(
        kind: AgentLoopRowKind?,
        mapped: MessageParam?,
    ): List<String> {
        if (mapped == null) return emptyList()
        if (kind is AgentLoopRowKind.AssistantText) {
            return kind.toolCalls.mapNotNull { tc -> tc.id }
        }
        return emptyList()
    }

    private fun embedIndexSidecars(
        index: Int,
        baseContent: String,
        appendOnly: ProviderAppendOnlyContext,
        wireSidecar: ResolvedSidecar?,
        liveSidecarInsertIndex: Int,
    ): String {
        val markers =
            SessionIndexVolatilePlacement.sidecarMarkersForSessionIndex(
                sessionIndex = index,
                frozenSidecars = appendOnly.frozenSidecarsForWireReplay(),
                preRetrievalSidecar = null,
                preRetrievalInsertIndex = null,
                liveSidecar = wireSidecar,
                tailInsertIndex = liveSidecarInsertIndex,
            )
        return SidecarUserContentEmbedder.embed(baseContent, markers)
    }

    private fun resolveThinkingBudget(options: GenerationOptions): Long? =
        when {
            options.reasoningBudget > 0 -> options.reasoningBudget.toLong().coerceAtLeast(1024L)
            else ->
                when (options.reasoningEffort) {
                    null -> null
                    ApiReasoningEffort.NONE -> null
                    ApiReasoningEffort.LOW -> 1024L
                    ApiReasoningEffort.MEDIUM -> ProviderInferenceConstants.ANTHROPIC_THINKING_BUDGET_MEDIUM
                    ApiReasoningEffort.HIGH -> 2048L
                    ApiReasoningEffort.XHIGH -> ProviderInferenceConstants.ANTHROPIC_THINKING_BUDGET_XHIGH
                }
        }
}

internal fun ToolDefinition.toAnthropicTool(cacheControl: CacheControlEphemeral? = null): Tool {
    val builder =
        Tool
            .builder()
            .name(name)
            .description(description)
            .inputSchema(
                Tool.InputSchema
                    .builder()
                    .type(com.anthropic.core.JsonValue.from("object"))
                    .properties(anthropicToolProperties())
                    .required(schema.required)
                    .build(),
            ).strict(true)
    if (cacheControl != null) {
        builder.cacheControl(cacheControl)
    }
    return builder.build()
}

private fun ToolDefinition.anthropicToolProperties(): Tool.InputSchema.Properties {
    val builder = Tool.InputSchema.Properties.builder()
    schema.properties.forEach { (key, value) ->
        builder.putAdditionalProperty(key, value.toAnthropicJsonValue())
    }
    schema.fullSchemaOverride?.get("definitions")?.let { defs ->
        if (defs is JsonObject) {
            builder.putAdditionalProperty("definitions", com.anthropic.core.JsonValue.from(defs.toWireMap()))
        }
    }
    schema.fullSchemaOverride?.get("\$defs")?.let { defs ->
        if (defs is JsonObject) {
            builder.putAdditionalProperty("\$defs", com.anthropic.core.JsonValue.from(defs.toWireMap()))
        }
    }
    return builder.build()
}
