package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.util.ToolIntentActivationDecision
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolFamily
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import kotlinx.coroutines.flow.first

internal val PRELOADED_TOOL_NAMES =
    setOf(
        ToolDefinition.SEARCH_TOOLS.name,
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

/** The turn's resolved media tools, bundled for eligibility assembly. */
internal data class MediaToolSelection(
    val imageTool: ToolDefinition?,
    val videoTool: ToolDefinition?,
    val musicTool: ToolDefinition?,
)

/** Tools eligible for this turn given the configured skills, CAC access, and media tools. */
// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal fun eligibleTools(
    webSearchConfigured: Boolean,
    xSearchConfigured: Boolean,
    cacConfigured: Boolean,
    isLocalModel: Boolean,
    imageHandling: ChatImageHandling,
    mediaTools: MediaToolSelection,
): List<ToolDefinition> =
    eligibleToolsForDocumentRoute(
        webSearchConfigured = webSearchConfigured,
        xSearchConfigured = xSearchConfigured,
        cacDocumentPathActive = cacConfigured && !isLocalModel,
        imageHandling = imageHandling,
        mediaTools = mediaTools,
    )

/**
 * Document creation routing (ENC-1092): exactly one document path per turn.
 * CAC active (configured+reachable, non-local model) → coding tools only,
 * the docgen artifact tools stay out. Otherwise → the docgen artifact
 * tools are the document path and coding tools stay out.
 */
internal fun eligibleToolsForDocumentRoute(
    webSearchConfigured: Boolean,
    xSearchConfigured: Boolean,
    cacDocumentPathActive: Boolean,
    imageHandling: ChatImageHandling,
    mediaTools: MediaToolSelection,
): List<ToolDefinition> =
    buildList {
        add(ToolDefinition.SEARCH_TOOLS)
        add(ToolDefinition.READ_CONTEXT_REFERENCE)
        if (webSearchConfigured) {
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
        if (xSearchConfigured) {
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
    sessionActivatedNames: Set<String>,
): List<com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry> =
    eligibleTools.map { tool ->
        val disclosureMode =
            when {
                tool.name in PRELOADED_TOOL_NAMES ->
                    com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode.PRELOADED
                tool.name in sessionActivatedNames ->
                    com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode.INTENT_ACTIVATED
                else ->
                    com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode.DISCLOSE_ON_DEMAND
            }
        tool.catalogEntry().copy(disclosureMode = disclosureMode)
    }

internal fun resolvePreloadedActiveToolNames(
    webSearchConfigured: Boolean,
    xSearchConfigured: Boolean,
    imageHandling: ChatImageHandling,
    sessionActivatedNames: Set<String>,
): Set<String> =
    buildSet {
        add(ToolDefinition.SEARCH_TOOLS.name)
        // Preload read_context_reference: it is the universal affordance for reading spilled
        // tool outputs, so it is almost always activated mid-session on the first spill. Adding
        // it lazily inserts a new tool into the (alphabetically sorted) wire tools[] block, which
        // sits before the system prompt + conversation and busts the entire provider prompt-cache
        // prefix. Preloading keeps the active set stable from turn 1 for a tiny token cost.
        add(ToolDefinition.READ_CONTEXT_REFERENCE.name)
        if (webSearchConfigured) {
            add(ToolDefinition.WEB_SEARCH.name)
            add(ToolDefinition.WEB_EXTRACT.name)
        }
        // Preload search_x_recent on par with web_search: it is high-frequency, and intent-only
        // activation inserts it into the sorted wire tools[] block mid-session, busting the
        // prompt-cache prefix. Preloading whenever X search is configured keeps the active set
        // stable from turn 1. Companion X tools (threads/trending/etc.) stay discover-on-demand.
        if (xSearchConfigured) {
            add(ToolDefinition.X_SEARCH.name)
        }
        if (imageHandling == ChatImageHandling.TOOL) {
            add(ToolDefinition.ATTACHED_IMAGE_INSPECT.name)
        }
        addAll(sessionActivatedNames)
    }
