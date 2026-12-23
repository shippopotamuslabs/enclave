package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.NoopToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.inference.PromptComposerPort
import com.browntowndev.enclave.application.port.inference.SearchIntentClassifierPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.inference.ToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.repository.AllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.DenyAllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.util.ToolIntentActivationDecision
import com.browntowndev.enclave.application.util.ToolIntentActivationPolicy
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.ResolvedImageTarget
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.inference.ToolFamily
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.ContextWindowPlanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first

class ChatInferenceRequestPreparer(
    private val turnContextDependencies: TurnContextDependencies,
    private val settingsRepository: SettingsPort,
    private val entitlementPort: EntitlementPort,
    private val embeddingEnginePort: EmbeddingEnginePort,
    private val promptComposer: PromptComposerPort,
    private val searchIntentClassifier: SearchIntentClassifierPort = DummySearchIntentClassifier,
    private val monotonicToolActivation: MonotonicToolActivationPort,
    private val toolSearchEmbeddingCache: ToolSearchEmbeddingCachePort = NoopToolSearchEmbeddingCachePort,
    private val allowedExtractUrlStore: AllowedExtractUrlStorePort = DenyAllowedExtractUrlStorePort,
    private val clock: Clock,
    private val turnContextContributors: List<TurnContextContributor>,
) {

    suspend operator fun invoke(
        prompt: String,
        chatId: ChatId,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        modelType: ModelType,
        explicitConfiguration: ActiveModelConfiguration? = null,
        historyMessages: List<Message>? = null,
    ): PreparedChatInferenceRequest {
        val searchConfig =
            resolveSearchConfiguration(
                prompt = prompt,
                chatId = chatId,
                userMessageId = userMessageId,
                modelType = modelType,
                explicitConfiguration = explicitConfiguration,
                historyMessages = historyMessages,
            )
        val turnResolution =
            resolveTurnContributions(
                prompt = prompt,
                chatId = chatId,
                userMessageId = userMessageId,
                assistantMessageId = assistantMessageId,
                modelType = modelType,
                historyMessages = historyMessages,
                searchConfig = searchConfig,
            )
        val toolPlan =
            resolveToolActivationPlan(
                chatId = chatId,
                searchConfig = searchConfig,
                turnResolution = turnResolution,
            )
        return buildPreparedChatRequest(
            prompt = prompt,
            chatId = chatId,
            userMessageId = userMessageId,
            assistantMessageId = assistantMessageId,
            modelType = modelType,
            searchConfig = searchConfig,
            turnResolution = turnResolution,
            toolPlan = toolPlan,
        )
    }

    private class TurnResolution(
        val intentDecision: ToolIntentActivationDecision,
        val resolved: ResolvedContributions,
        val resolvedImageTarget: ResolvedImageTarget?,
        val hasImageContext: Boolean,
        val imageHandling: ChatImageHandling,
        val imageTool: ToolDefinition?,
        val videoTool: ToolDefinition?,
        val musicTool: ToolDefinition?,
    )

    private suspend fun resolveSearchConfiguration(
        prompt: String,
        chatId: ChatId,
        userMessageId: MessageId,
        modelType: ModelType,
        explicitConfiguration: ActiveModelConfiguration?,
        historyMessages: List<Message>?,
    ): SearchConfiguration {
        val settings = settingsRepository.settingsFlow.first()
        val config = explicitConfiguration ?: turnContextDependencies.activeModelProvider.getActiveConfiguration(modelType)
        allowedExtractUrlStore.registerUrlsFromText(chatId, prompt)
        // ENC-1156: a Provided assignment for this slot also configures
        // search when the user toggle is on — the tool executors route
        // to the Provided proxy when no BYOK key is present and fall
        // back to the existing direct path signed-out (executor gates
        // on the ID token), so eligibility widens here but execution
        // routing stays in the executors.
        val providedAssignment =
            turnContextDependencies.defaultModelRepository.getDefault(modelType)?.source == ModelSource.PROVIDED
        val webSearchConfigured =
            settings.isWebSearchSkillConfigured || (settings.searchEnabled && providedAssignment)
        val xSearchConfigured =
            settings.isXSearchSkillConfigured || (settings.xSearchEnabled && providedAssignment)
        val cacAccess = entitlementPort.entitlementState.value.toCacAccess()
        val cacConfigured = cacAccess == CacAccess.Live
        // Turn-local history snapshot (ENC-641): the executor loads the conversation
        // once and shares it with URL registration, image resolution, and
        // rehydration. Standalone callers load here only when web-search URL
        // registration actually needs history (WEB_EXTRACT is unavailable
        // otherwise); on any other path they fall back to the repository reads.
        val turnHistory =
            resolveTurnHistory(
                historyMessages = historyMessages,
                webSearchConfigured = webSearchConfigured,
                chatId = chatId,
            )
        registerHistoryUrls(
            chatId = chatId,
            turnHistory = turnHistory,
        )
        // Turn snapshot first for the current message; standalone callers
        // keep the repository read exactly as before.
        val userMessage =
            resolveUserMessage(
                historyMessages = historyMessages,
                userMessageId = userMessageId,
            )
        val reasoningBudget = resolveLocalReasoningBudget(config)
        return SearchConfiguration(
            settings = settings,
            config = config,
            webSearchConfigured = webSearchConfigured,
            xSearchConfigured = xSearchConfigured,
            cacAccess = cacAccess,
            cacConfigured = cacConfigured,
            userMessage = userMessage,
            reasoningBudget = reasoningBudget,
        )
    }

    private suspend fun resolveTurnContributions(
        prompt: String,
        chatId: ChatId,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        modelType: ModelType,
        historyMessages: List<Message>?,
        searchConfig: SearchConfiguration,
    ): TurnResolution {
        val embedding = resolveEmbedding(prompt)

        val intentDecision =
            ToolIntentActivationPolicy.resolve(
                prompt = prompt,
                embedding = embedding,
                settings = searchConfig.settings,
                classifier = searchIntentClassifier,
                cacAccess = searchConfig.cacAccess,
            )

        val turnContext =
            TurnContext(
                prompt = prompt,
                chatId = chatId,
                userMessageId = userMessageId,
                assistantMessageId = assistantMessageId,
                modelType = modelType,
                config = searchConfig.config,
                embedding = embedding,
                intentDecision = intentDecision,
                xSearchConfigured = searchConfig.xSearchConfigured,
                historyMessages = historyMessages,
            )
        // Local-lane contributors run first: their failures abort before
        // any external dispatch. Embedding computation above is
        // local-only work. Results merge in original list order.
        val contributions = runContributions(turnContext)
        val resolved = resolveContributions(contributions)
        val resolvedImageTarget = resolved.visionContribution?.resolvedImageTarget
        val hasImageContext = resolvedImageTarget != null
        val imageHandling = resolved.visionContribution?.imageHandling ?: ChatImageHandling.NONE
        val imageTool = resolved.mediaContribution?.imageTool
        val videoTool = resolved.mediaContribution?.videoTool
        val musicTool = resolved.mediaContribution?.musicTool
        return TurnResolution(
            intentDecision = intentDecision,
            resolved = resolved,
            resolvedImageTarget = resolvedImageTarget,
            hasImageContext = hasImageContext,
            imageHandling = imageHandling,
            imageTool = imageTool,
            videoTool = videoTool,
            musicTool = musicTool,
        )
    }

    private suspend fun resolveToolActivationPlan(
        chatId: ChatId,
        searchConfig: SearchConfiguration,
        turnResolution: TurnResolution,
    ): ToolActivationPlan {
        val strategy = resolveStrategy(searchConfig.config)

        val toolingEnabled = true // Memory tools are always available
        val rawIntentActivatedNames = rawIntentActivatedNames(turnResolution.intentDecision)

        monotonicToolActivation.recordActivation(chatId, rawIntentActivatedNames)
        val sessionActivatedNames = monotonicToolActivation.activatedNames(chatId)

        val eligibleTools =
            eligibleTools(
                webSearchConfigured = searchConfig.webSearchConfigured,
                xSearchConfigured = searchConfig.xSearchConfigured,
                cacConfigured = searchConfig.cacConfigured,
                imageHandling = turnResolution.imageHandling,
                imageTool = turnResolution.imageTool,
                videoTool = turnResolution.videoTool,
                musicTool = turnResolution.musicTool,
            )

        val toolCatalog =
            buildToolCatalog(
                eligibleTools = eligibleTools,
                sessionActivatedNames = sessionActivatedNames,
            )

        val activeToolNames =
            resolvePreloadedActiveToolNames(
                webSearchConfigured = searchConfig.webSearchConfigured,
                xSearchConfigured = searchConfig.xSearchConfigured,
                imageHandling = turnResolution.imageHandling,
                sessionActivatedNames = sessionActivatedNames,
            )
        val activeTools =
            eligibleTools.filter { tool ->
                tool.name in activeToolNames
            }
        val toolSearchIndex = resolveToolSearchIndex(toolingEnabled = toolingEnabled, toolCatalog = toolCatalog)
        return ToolActivationPlan(
            strategy = strategy,
            toolingEnabled = toolingEnabled,
            toolCatalog = toolCatalog,
            activeTools = activeTools,
            toolSearchIndex = toolSearchIndex,
        )
    }

    private fun buildPreparedChatRequest(
        prompt: String,
        chatId: ChatId,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        modelType: ModelType,
        searchConfig: SearchConfiguration,
        turnResolution: TurnResolution,
        toolPlan: ToolActivationPlan,
    ): PreparedChatInferenceRequest {
        val resolved = turnResolution.resolved
        val config = searchConfig.config
        val composedPrompts =
            composeInferencePrompts(
                toolingEnabled = toolPlan.toolingEnabled,
                configSystemPrompt = config?.systemPrompt,
                toolCatalog = toolPlan.toolCatalog,
                activeTools = toolPlan.activeTools,
                chatId = chatId.value,
                strategy = toolPlan.strategy,
                coreMemories = resolved.coreMemories,
                retrievedMemories = resolved.retrievedMemories,
                retrievedSearchResults = resolved.retrievedSearchResults,
                retrievedXSearchResults = resolved.retrievedXSearchResults,
                isLocal = config?.isLocal == true,
                contextWindow = config?.contextWindow,
            )

        return PreparedChatInferenceRequest(
            prompt =
                prepareChatPrompt(
                    prompt = promptWithTemporalMetadata(prompt),
                    hasImageContext = turnResolution.hasImageContext,
                    imageHandling = turnResolution.imageHandling,
                    fileAttachments = searchConfig.userMessage?.content?.fileAttachments ?: emptyList(),
                ),
            preRetrievalSources = resolved.preRetrievalSources,
            preRetrievalXResultJson = resolved.retrievedXSearchResults,
            options =
                buildGenerationOptions(
                    reasoningBudget = searchConfig.reasoningBudget,
                    modelType = modelType,
                    config = config,
                    composedPrompts = composedPrompts,
                    imageHandling = turnResolution.imageHandling,
                    resolvedImageUris = turnResolution.resolvedImageTarget?.imageUris.orEmpty(),
                    toolingEnabled = toolPlan.toolingEnabled,
                    toolCatalog = toolPlan.toolCatalog,
                    activeTools = toolPlan.activeTools,
                    toolSearchIndex = toolPlan.toolSearchIndex,
                    strategy = toolPlan.strategy,
                    chatId = chatId,
                    userMessageId = userMessageId,
                    assistantMessageId = assistantMessageId,
                ).copy(
                    hasUntrustedContext =
                        hasUntrustedContext(
                            preRetrievalSources = resolved.preRetrievalSources,
                            userMessage = searchConfig.userMessage,
                        ),
                ),
        )
    }

    /**
     * Turn-local history snapshot when supplied; standalone callers load only when
     * web-search URL registration actually needs history, degrading to null on failure.
     */
    private suspend fun resolveTurnHistory(
        historyMessages: List<Message>?,
        webSearchConfigured: Boolean,
        chatId: ChatId,
    ): List<Message>? =
        historyMessages
            ?: if (webSearchConfigured) {
                try {
                    turnContextDependencies.messageRepository.getMessagesForChat(chatId)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }

    /** Registers extractable URLs found in prior USER messages of the turn snapshot. */
    private fun registerHistoryUrls(
        chatId: ChatId,
        turnHistory: List<Message>?,
    ) {
        turnHistory
            ?.asSequence()
            ?.filter { it.role == Role.USER }
            ?.forEach { message ->
                allowedExtractUrlStore.registerUrlsFromText(chatId, message.content.text)
            }
    }

    /** The current user message from the turn snapshot, or the standalone repository read. */
    private suspend fun resolveUserMessage(
        historyMessages: List<Message>?,
        userMessageId: MessageId,
    ): Message? =
        historyMessages?.firstOrNull { it.id == userMessageId }
            ?: turnContextDependencies.messageRepository.getMessageById(userMessageId)

    /** Prompt embedding for intent/memory retrieval; null for blank prompts. */
    private suspend fun resolveEmbedding(prompt: String): FloatArray? =
        if (prompt.isNotBlank()) embeddingEnginePort.getEmbedding(prompt) else null

    /**
     * Runs turn-context contributors: LOCAL lane first (failures abort before any
     * external dispatch), then EXTERNAL lane concurrently; results merge in list order.
     */
    private suspend fun runContributions(turnContext: TurnContext): List<TurnContextContribution> =
        coroutineScope {
            val slots = arrayOfNulls<TurnContextContribution>(turnContextContributors.size)
            turnContextContributors.forEachIndexed { index, contributor ->
                if (contributor.lane == TurnContextLane.LOCAL) {
                    slots[index] = contributor.contribute(turnContext)
                }
            }
            val externalIndices =
                turnContextContributors.mapIndexedNotNull { index, contributor ->
                    index.takeIf { contributor.lane == TurnContextLane.EXTERNAL }
                }
            val externalResults =
                externalIndices.map { index -> async { turnContextContributors[index].contribute(turnContext) } }.awaitAll()
            externalIndices.forEachIndexed { position, index -> slots[index] = externalResults[position] }
            slots.requireNoNulls().toList()
        }

    /** Contributions folded into the fields the request assembly consumes. */
    private data class ResolvedContributions(
        val coreMemories: List<Memory>,
        val retrievedMemories: List<Memory>,
        val retrievedSearchResults: String?,
        val retrievedXSearchResults: String?,
        val preRetrievalSources: List<WebSearchSource>,
        val visionContribution: VisionContribution?,
        val mediaContribution: TurnContextContribution.MediaContribution?,
    )

    /** Folds raw contributor outputs into memories, pre-retrieval results/sources, vision, and media. */
    private fun resolveContributions(contributions: List<TurnContextContribution>): ResolvedContributions {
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
    private fun resolveStrategy(config: ActiveModelConfiguration?): ToolCallStrategy =
        when {
            config?.isLocal == true -> localToolCallStrategy(config.localModelFormat)
            config?.isLocal == false -> ToolCallStrategy.SDK_NATIVE
            else -> ToolCallStrategy.JSON_XML_ENVELOPE
        }

    /** Local tool-call strategy: LiteRT-native for LiteRT formats, envelope otherwise. */
    private fun localToolCallStrategy(format: ModelFileFormat?): ToolCallStrategy =
        when (format) {
            ModelFileFormat.LITERTLM, ModelFileFormat.LITERT_ALIAS -> ToolCallStrategy.LITE_RT_NATIVE
            else -> ToolCallStrategy.JSON_XML_ENVELOPE
        }

    /** Tool names the intent decision activates for this turn (before monotonic recording). */
    private fun rawIntentActivatedNames(intentDecision: ToolIntentActivationDecision): Set<String> =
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

    /** Tools eligible for this turn given the configured skills, CAC access, and media tools. */
    private fun eligibleTools(
        webSearchConfigured: Boolean,
        xSearchConfigured: Boolean,
        cacConfigured: Boolean,
        imageHandling: ChatImageHandling,
        imageTool: ToolDefinition?,
        videoTool: ToolDefinition?,
        musicTool: ToolDefinition?,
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
            add(ToolDefinition.START_ARTIFACT)
            add(ToolDefinition.APPEND_BLOCKS)
            add(ToolDefinition.SEARCH_CURRENT_ARTIFACT)
            if (xSearchConfigured) {
                add(ToolDefinition.X_SEARCH)
                // X companions from the domain tool family anchor list (ENC-975);
                // X_SEARCH stays separate — it is deliberately not a hint anchor.
                ToolFamily.X_COMPANION.anchorToolNames.forEach { companionName ->
                    ToolDefinition.fromName(companionName)?.let { add(it) }
                }
            }
            if (cacConfigured) {
                addAll(ToolDefinition.CODING_TOOLS)
            }
            // Media eligibility anchors from the domain tool family (ENC-975);
            // the factory-built tools carry the GENERATE_* names.
            imageTool?.takeIf { it.name in ToolFamily.MEDIA.anchorToolNames }?.let { add(it) }
            videoTool?.takeIf { it.name in ToolFamily.MEDIA.anchorToolNames }?.let { add(it) }
            musicTool?.takeIf { it.name in ToolFamily.MEDIA.anchorToolNames }?.let { add(it) }
        }

    /** Whether the turn carries untrusted context (pre-retrieved sources or file attachments). */
    private fun hasUntrustedContext(
        preRetrievalSources: List<WebSearchSource>,
        userMessage: Message?,
    ): Boolean =
        preRetrievalSources.isNotEmpty() ||
            userMessage?.content?.fileAttachments?.isNotEmpty() == true

    private fun buildGenerationOptions(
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

    private fun promptWithTemporalMetadata(prompt: String): String {
        val formattedTime = formatSentAtTimestamp(clock.currentTimeMillis())
        return "$prompt\n\n[Metadata: Sent at $formattedTime]"
    }

    private fun composeInferencePrompts(
        toolingEnabled: Boolean,
        configSystemPrompt: String?,
        toolCatalog: List<com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry>,
        activeTools: List<ToolDefinition>,
        chatId: String,
        strategy: ToolCallStrategy,
        coreMemories: List<com.browntowndev.enclave.domain.model.memory.Memory>,
        retrievedMemories: List<com.browntowndev.enclave.domain.model.memory.Memory>,
        retrievedSearchResults: String?,
        retrievedXSearchResults: String?,
        isLocal: Boolean,
        contextWindow: Int?,
    ): ComposedInferencePrompts {
        val compactStaticPrompt = ContextWindowPlanner.isSmallContextLocalWindow(isLocal, contextWindow)
        val rawVolatileTurnContext =
            promptComposer.composeVolatileTurnContext(
                retrievedMemories = retrievedMemories,
                retrievedSearchResults = retrievedSearchResults,
                retrievedXSearchResults = retrievedXSearchResults,
            )
        val volatileTurnContext =
            if (compactStaticPrompt) {
                ContextWindowPlanner.compactVolatileTurnContext(rawVolatileTurnContext, contextWindow)
            } else {
                rawVolatileTurnContext
            }
        val systemPrompt =
            if (toolingEnabled) {
                promptComposer.compose(
                    baseSystemPrompt = configSystemPrompt,
                    toolCatalog = toolCatalog,
                    activeTools = activeTools,
                    currentChatId = chatId,
                    strategy = strategy,
                    coreMemories = coreMemories,
                    retrievedMemories = emptyList(),
                    retrievedSearchResults = null,
                    retrievedXSearchResults = null,
                    compactStaticPrompt = compactStaticPrompt,
                )
            } else {
                configSystemPrompt
            }
        return ComposedInferencePrompts(
            systemPrompt = systemPrompt,
            volatileTurnContext = volatileTurnContext,
        )
    }

    private fun buildToolCatalog(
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

    private fun resolvePreloadedActiveToolNames(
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

    private suspend fun resolveToolSearchIndex(
        toolingEnabled: Boolean,
        toolCatalog: List<com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry>,
    ): com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot? =
        if (!toolingEnabled) {
            null
        } else {
            ToolSearchCatalogBuilder.build(
                catalog = toolCatalog,
                embeddingEngine = embeddingEnginePort,
                embeddingCache = toolSearchEmbeddingCache,
            )
        }

    companion object {
        private val PRELOADED_TOOL_NAMES =
            setOf(
                ToolDefinition.SEARCH_TOOLS.name,
                ToolDefinition.READ_CONTEXT_REFERENCE.name,
                ToolDefinition.WEB_SEARCH.name,
                ToolDefinition.WEB_EXTRACT.name,
                ToolDefinition.X_SEARCH.name,
                ToolDefinition.ATTACHED_IMAGE_INSPECT.name,
            )
    }
}

private fun resolveLocalReasoningBudget(config: ActiveModelConfiguration?): Int {
    if (
        config?.isLocal != true ||
        config.localModelFormat != ModelFileFormat.GGUF ||
        !config.thinkingEnabled
    ) {
        return 0
    }
    return config.reasoningBudget
        ?: LocalModelConfiguration.defaultReasoningBudget(config.contextWindow ?: 4096)
}

data class PreparedChatInferenceRequest(
    val prompt: String,
    val options: GenerationOptions,
    val preRetrievalSources: List<WebSearchSource> = emptyList(),
    val preRetrievalXResultJson: String? = null,
)

private data class ComposedInferencePrompts(
    val systemPrompt: String?,
    val volatileTurnContext: String?,
)

internal enum class ChatImageHandling {
    NONE,
    DIRECT,
    TOOL,
}

internal fun prepareChatPrompt(
    prompt: String,
    hasImageContext: Boolean,
    imageHandling: ChatImageHandling,
    fileAttachments: List<com.browntowndev.enclave.domain.model.chat.FileAttachment> = emptyList(),
): String {
    val filePrefix =
        if (fileAttachments.isNotEmpty()) {
            fileAttachments.joinToString(separator = "\n\n") { file ->
                """
                File attached: ${file.name}
                Content:
                ${file.content}
                """.trimIndent()
            }
        } else {
            null
        }

    val imagePrefix =
        if (hasImageContext && imageHandling != ChatImageHandling.NONE) {
            when (imageHandling) {
                ChatImageHandling.DIRECT -> "The user attached one or more images."
                ChatImageHandling.TOOL -> "The user attached one or more images. If you need to inspect them, use attached_image_inspect."
                ChatImageHandling.NONE -> "The user attached one or more images."
            }
        } else {
            null
        }

    val contextHeader =
        listOfNotNull(filePrefix, imagePrefix)
            .joinToString(separator = "\n\n")

    if (contextHeader.isBlank()) return prompt

    return if (prompt.isBlank()) {
        """
        $contextHeader

        Respond helpfully based on the context.
        """.trimIndent()
    } else {
        """
        $contextHeader

        User request:
        ${prompt.trim()}
        """.trimIndent()
    }
}

object DummySearchIntentClassifier : SearchIntentClassifierPort {
    override fun requiresSearch(
        embedding: FloatArray,
        threshold: Float,
    ): Boolean = false

    override fun getSearchIntentProbability(embedding: FloatArray): Float = 0.0f
}

object DummyToolExecutor : ToolExecutorPort {
    override suspend fun execute(request: ToolCallRequest): ToolExecutionResult = ToolExecutionResult(request.toolName, "{}")
}

private class SearchConfiguration(
    val settings: SettingsData,
    val config: ActiveModelConfiguration?,
    val webSearchConfigured: Boolean,
    val xSearchConfigured: Boolean,
    val cacAccess: CacAccess,
    val cacConfigured: Boolean,
    val userMessage: Message?,
    val reasoningBudget: Int,
)

private class ToolActivationPlan(
    val strategy: ToolCallStrategy,
    val toolingEnabled: Boolean,
    val toolCatalog: List<ToolCatalogEntry>,
    val activeTools: List<ToolDefinition>,
    val toolSearchIndex: ToolSearchIndexSnapshot?,
)

