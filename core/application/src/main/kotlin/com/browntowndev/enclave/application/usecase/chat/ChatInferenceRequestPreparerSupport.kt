package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.util.ToolIntentActivationDecision
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.LiteRtNativeToolNames
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode
import com.browntowndev.enclave.domain.model.inference.ToolFamily
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import kotlinx.coroutines.flow.first

/**
 * Always-upfront core tools independent of family bundles (ENC-1318).
 * Kept for callers inspecting the minimal static core set.
 */
internal val PRELOADED_TOOL_NAMES =
    setOf(
        ToolDefinition.READ_CONTEXT_REFERENCE.name,
        ToolDefinition.WEB_SEARCH.name,
        ToolDefinition.WEB_EXTRACT.name,
        ToolDefinition.X_SEARCH.name,
        ToolDefinition.ATTACHED_IMAGE_INSPECT.name,
    )

/** Folds raw contributor outputs into memories, pre-retrieval results/sources, vision, and media. */
internal fun resolveContributions(contributions: List<TurnContextContribution>): ResolvedContributions {
    val memoryContributions =
        contributions.filterIsInstance<TurnContextContribution.MemoryContribution>()
    return ResolvedContributions(
        coreMemories = memoryContributions.flatMap { it.coreMemories },
        retrievedMemories = memoryContributions.flatMap { it.retrievedMemories },
        retrievedSearchResults =
            contributions.firstNotNullOfOrNull { contribution ->
                (contribution as? TurnContextContribution.WebSearchContribution)?.resultJson
            },
        retrievedXSearchResults =
            contributions.firstNotNullOfOrNull { contribution ->
                (contribution as? TurnContextContribution.XSearchContribution)?.resultJson
            },
        preRetrievalSources =
            contributions.flatMap { contribution ->
                (contribution as? TurnContextContribution.WebSearchContribution)?.sources
                    ?: (contribution as? TurnContextContribution.XSearchContribution)?.sources
                    ?: emptyList()
            },
        visionContribution =
            contributions.firstNotNullOfOrNull { contribution ->
                contribution as? VisionContribution
            },
        mediaContribution =
            contributions.firstNotNullOfOrNull { contribution ->
                contribution as? TurnContextContribution.MediaContribution
            },
    )
}

/** Tool-call wire strategy for the active configuration's source and local file format. */
internal fun resolveStrategy(config: ActiveModelConfiguration?): ToolCallStrategy =
    when {
        config?.isLocal == true -> localToolCallStrategy(config.localModelFormat)
        config?.isLocal == false -> ToolCallStrategy.SDK_NATIVE
        else -> ToolCallStrategy.JSON_XML_ENVELOPE
    }

/** Local tool-call strategy: LiteRT-native for LiteRT formats, envelope otherwise. */
internal fun localToolCallStrategy(format: ModelFileFormat?): ToolCallStrategy =
    when (format) {
        ModelFileFormat.LITERTLM, ModelFileFormat.LITERT_ALIAS -> ToolCallStrategy.LITE_RT_NATIVE
        else -> ToolCallStrategy.JSON_XML_ENVELOPE
    }

/** Tool names the intent decision activates for this turn (before monotonic recording). */
internal fun rawIntentActivatedNames(intentDecision: ToolIntentActivationDecision): Set<String> =
    buildSet {
        if (intentDecision.activateArtifactTools) {
            add(ToolDefinition.START_ARTIFACT.name)
            add(ToolDefinition.APPEND_BLOCKS.name)
            add(ToolDefinition.SEARCH_CURRENT_ARTIFACT.name)
        }
        if (intentDecision.activateCodingTools) {
            addAll(ToolDefinition.CODING_TOOL_NAMES)
        }
        if (intentDecision.activateSearchX) {
            add(ToolDefinition.X_SEARCH.name)
        }
    }

internal data class ToolSkillFlags(
    val webSearchConfigured: Boolean,
    val xSearchConfigured: Boolean,
    val hasDeferredExtensions: Boolean = false,
)

/** The turn's resolved media tools, bundled for eligibility assembly. */
internal data class MediaToolSelection(
    val imageTool: ToolDefinition?,
    val videoTool: ToolDefinition?,
    val musicTool: ToolDefinition?,
)

/** Tools eligible for this turn given the configured skills, CAC access, and media tools. */
/**
 * Tools eligible for this turn given the configured skills and media tools.
 *
 * Document creation routing (ENC-1092): exactly one document path per turn.
 * [cacDocumentPathActive] (CAC configured+reachable, non-local model) →
 * coding tools only, the docgen artifact tools stay out. Otherwise → the
 * docgen artifact tools are the document path and coding tools stay out.
 *
 * Built-in catalog tools are exposed statically in prefix-stable, atomic
 * family bundles (ENC-1318). `tool_discovery_tool` is only added when
 * non-built-in (extension/MCP) tools require deferred discovery.
 */
internal fun eligibleTools(
    skillFlags: ToolSkillFlags,
    cacDocumentPathActive: Boolean,
    imageHandling: ChatImageHandling,
    mediaTools: MediaToolSelection,
): List<ToolDefinition> =
    buildList {
        if (skillFlags.hasDeferredExtensions) {
            add(ToolDefinition.SEARCH_TOOLS)
        }
        add(ToolDefinition.READ_CONTEXT_REFERENCE)
        if (skillFlags.webSearchConfigured) {
            add(ToolDefinition.WEB_SEARCH)
            add(ToolDefinition.WEB_EXTRACT)
        }
        if (imageHandling == ChatImageHandling.TOOL) add(ToolDefinition.ATTACHED_IMAGE_INSPECT)
        add(ToolDefinition.SEARCH_CHAT_HISTORY)
        add(ToolDefinition.SEARCH_CHAT)
        add(ToolDefinition.GET_MESSAGE_CONTEXT)
        add(ToolDefinition.MANAGE_MEMORIES)
        if (!cacDocumentPathActive) {
            add(ToolDefinition.START_ARTIFACT)
            add(ToolDefinition.APPEND_BLOCKS)
            add(ToolDefinition.SEARCH_CURRENT_ARTIFACT)
        }
        if (skillFlags.xSearchConfigured) {
            add(ToolDefinition.X_SEARCH)
            // X companions from the domain tool family anchor list (ENC-975);
            // X_SEARCH stays separate — it is deliberately not a hint anchor.
            ToolFamily.X_COMPANION.anchorToolNames.forEach { companionName ->
                ToolDefinition.fromName(companionName)?.let { add(it) }
            }
        }
        if (cacDocumentPathActive) {
            addAll(ToolDefinition.CODING_TOOLS)
        }
        // Media eligibility anchors from the domain tool family (ENC-975);
        // the factory-built tools carry the GENERATE_* names.
        mediaTools.imageTool?.takeIf { it.name in ToolFamily.MEDIA.anchorToolNames }?.let { add(it) }
        mediaTools.videoTool?.takeIf { it.name in ToolFamily.MEDIA.anchorToolNames }?.let { add(it) }
        mediaTools.musicTool?.takeIf { it.name in ToolFamily.MEDIA.anchorToolNames }?.let { add(it) }
        // Library documents (ENC-1093): always eligible on both document
        // paths, since both replace an attached document in place.
        ToolFamily.LIBRARY.anchorToolNames.forEach { libraryName ->
            ToolDefinition.fromName(libraryName)?.let { add(it) }
        }
    }

/** Whether the turn carries untrusted context (pre-retrieved sources or file attachments). */
internal fun hasUntrustedContext(
    preRetrievalSources: List<WebSearchSource>,
    userMessage: Message?,
): Boolean =
    preRetrievalSources.isNotEmpty() ||
        userMessage?.content?.fileAttachments?.isNotEmpty() == true

// ENC-943 (LongParameterList, 14 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal fun buildGenerationOptions(
    reasoningBudget: Int,
    modelType: ModelType,
    config: ActiveModelConfiguration?,
    composedPrompts: ComposedInferencePrompts,
    imageHandling: ChatImageHandling,
    resolvedImageUris: List<String>,
    toolingEnabled: Boolean,
    toolCatalog: List<ToolCatalogEntry>,
    activeTools: List<ToolDefinition>,
    toolSearchIndex: ToolSearchIndexSnapshot?,
    strategy: ToolCallStrategy,
    chatId: ChatId,
    userMessageId: MessageId,
    assistantMessageId: MessageId,
): GenerationOptions =
    GenerationOptions(
        reasoningBudget = reasoningBudget,
        modelType = modelType,
        modelId = config?.modelId,
        apiProvider = config?.apiProvider,
        apiModelPricing = config?.apiModelPricing,
        systemPrompt = composedPrompts.systemPrompt,
        volatileTurnContext = composedPrompts.volatileTurnContext,
        imageUris = if (imageHandling == ChatImageHandling.DIRECT) resolvedImageUris else emptyList(),
        reasoningEffort = config?.reasoningEffort,
        includeReasoningContentOnRequest = config?.includeReasoningContentOnRequest ?: false,
        temperature = config?.temperature?.toFloat(),
        topK = config?.topK,
        topP = config?.topP?.toFloat(),
        maxTokens = config?.maxTokens,
        contextWindow = config?.contextWindow,
        maxTokensDisabled = config?.maxTokensDisabled ?: false,
        temperatureDisabled = config?.temperatureDisabled ?: false,
        topPDisabled = config?.topPDisabled ?: false,
        topKDisabled = config?.topKDisabled ?: false,
        minPDisabled = config?.minPDisabled ?: false,
        frequencyPenaltyDisabled = config?.frequencyPenaltyDisabled ?: false,
        presencePenaltyDisabled = config?.presencePenaltyDisabled ?: false,
        toolingEnabled = toolingEnabled,
        toolCatalog = toolCatalog,
        activeTools = activeTools,
        toolSearchIndex = toolSearchIndex,
        toolCallStrategy = strategy,
        chatId = chatId,
        userMessageId = userMessageId,
        assistantMessageId = assistantMessageId,
    )

internal fun buildToolCatalog(
    eligibleTools: List<ToolDefinition>,
    staticActiveToolNames: Set<String>,
    sessionActivatedNames: Set<String>,
): List<ToolCatalogEntry> =
    eligibleTools.map { tool ->
        val disclosureMode =
            when {
                tool.name in staticActiveToolNames -> ToolDisclosureMode.PRELOADED
                tool.name in sessionActivatedNames -> ToolDisclosureMode.INTENT_ACTIVATED
                else -> ToolDisclosureMode.DISCLOSE_ON_DEMAND
            }
        tool.catalogEntry().copy(disclosureMode = disclosureMode)
    }

/**
 * Resolves the static, prefix-stable upfront active tool set for a turn (ENC-1318).
 *
 * - **LiteRT (`LITE_RT_NATIVE`)**: exposes only eligible tools in
 *   [LiteRtNativeToolNames.CALLABLE] upfront, with zero mid-turn tool-set
 *   mutation or conversation rebuilds.
 * - **All other paths (cloud / OpenAI-compatible / Provided / BYOK / Llama)**:
 *   attaches every eligible built-in tool's atomic family bundle (plus
 *   transitive prerequisites, intersected with [eligibleTools]) from turn 1.
 *   Non-built-in extension/MCP tools remain deferred until discovered via
 *   `tool_discovery_tool`.
 */
internal fun resolvePreloadedActiveToolNames(
    eligibleTools: List<ToolDefinition>,
    strategy: ToolCallStrategy,
    sessionActivatedNames: Set<String> = emptySet(),
): Set<String> {
    val eligibleNames = eligibleTools.mapTo(linkedSetOf()) { it.name }
    val staticBuiltIns =
        when (strategy) {
            ToolCallStrategy.LITE_RT_NATIVE ->
                eligibleNames.filterTo(linkedSetOf()) { name ->
                    name != ToolDefinition.SEARCH_TOOLS.name && LiteRtNativeToolNames.isCallable(name)
                }
            else -> {
                val builtInNames =
                    eligibleTools
                        .filter { tool -> ToolDefinition.fromName(tool.name) != null }
                        .map { it.name }
                ToolDefinition
                    .expandFamiliesAndPrerequisites(builtInNames)
                    .filterTo(linkedSetOf()) { it in eligibleNames }
            }
        }
    return buildSet {
        if (ToolDefinition.SEARCH_TOOLS.name in eligibleNames) {
            add(ToolDefinition.SEARCH_TOOLS.name)
        }
        addAll(staticBuiltIns)
        addAll(sessionActivatedNames.filter { it in eligibleNames })
    }
}
