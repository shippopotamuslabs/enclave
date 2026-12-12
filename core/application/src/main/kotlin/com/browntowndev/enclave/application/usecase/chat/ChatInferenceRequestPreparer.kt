package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.NoopToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.inference.PromptComposerPort
import com.browntowndev.enclave.application.port.inference.SearchIntentClassifierPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.inference.ToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.AllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.DenyAllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.MediaProviderPort
import com.browntowndev.enclave.application.port.repository.MemoriesPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.application.usecase.media.MediaToolDefinitionFactory
import com.browntowndev.enclave.application.util.ToolIntentActivationPolicy
import com.browntowndev.enclave.application.util.isWebSearchSkillConfigured
import com.browntowndev.enclave.application.util.isXSearchSkillConfigured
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
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.browntowndev.enclave.domain.model.inference.XSearchParams
import com.browntowndev.enclave.domain.model.memory.MemoryRetrievalPolicy
import com.browntowndev.enclave.domain.util.ContextWindowPlanner
import com.browntowndev.enclave.domain.util.SearchIntentPolicy
import com.browntowndev.enclave.domain.util.WebSearchResultParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class ChatInferenceRequestPreparer(
    private val activeModelProvider: ActiveModelProviderPort,
    private val settingsRepository: SettingsPort,
    private val messageRepository: MessagePort,
    private val memoriesRepository: MemoriesPort,
    private val embeddingEnginePort: EmbeddingEnginePort,
    private val promptComposer: PromptComposerPort,
    private val defaultModelRepository: DefaultModelPort,
    private val mediaProviderRepository: MediaProviderPort,
    private val mediaToolDefinitionFactory: MediaToolDefinitionFactory,
    private val getProviderCapabilitiesUseCase: GetProviderCapabilitiesUseCase,
    private val searchIntentClassifier: SearchIntentClassifierPort = DummySearchIntentClassifier,
    private val toolExecutor: ToolExecutorPort = DummyToolExecutor,
    private val monotonicToolActivation: MonotonicToolActivationPort = InMemoryMonotonicToolActivationStore(),
    private val toolSearchEmbeddingCache: ToolSearchEmbeddingCachePort = NoopToolSearchEmbeddingCachePort,
    private val allowedExtractUrlStore: AllowedExtractUrlStorePort = DenyAllowedExtractUrlStorePort,
) {
    private val dateTimeFormatter =
        DateTimeFormatter
            .ofPattern("EEEE, MMMM d, yyyy 'at' h:mm a")
            .withZone(ZoneId.systemDefault())
            .withLocale(Locale.getDefault())

    @Suppress("CyclomaticComplexMethod")
    suspend operator fun invoke(
        prompt: String,
        chatId: ChatId,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        modelType: ModelType,
        explicitConfiguration: ActiveModelConfiguration? = null,
        historyMessages: List<Message>? = null,
    ): PreparedChatInferenceRequest {
        val settings = settingsRepository.settingsFlow.first()
        val config = explicitConfiguration ?: activeModelProvider.getActiveConfiguration(modelType)
        allowedExtractUrlStore.registerUrlsFromText(chatId, prompt)
        val webSearchConfigured = settings.isWebSearchSkillConfigured()
        val xSearchConfigured = settings.isXSearchSkillConfigured()
        // Turn-local history snapshot (ENC-641): the executor loads the conversation
        // once and shares it with URL registration, image resolution, and
        // rehydration. Standalone callers load here only when web-search URL
        // registration actually needs history (WEB_EXTRACT is unavailable
        // otherwise); on any other path they fall back to the repository reads.
        val turnHistory: List<Message>? =
            historyMessages
                ?: if (webSearchConfigured) {
                    try {
                        messageRepository.getMessagesForChat(chatId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                } else {
                    null
                }
        turnHistory
            ?.asSequence()
            ?.filter { it.role == Role.USER }
            ?.forEach { message ->
                allowedExtractUrlStore.registerUrlsFromText(chatId, message.content.text)
            }
        val visionConfig = activeModelProvider.getActiveConfiguration(ModelType.VISION)
        // Only a caller-supplied snapshot switches resolution to in-memory;
        // standalone callers keep the repository reads exactly as before.
        val userMessage =
            historyMessages?.firstOrNull { it.id == userMessageId }
                ?: messageRepository.getMessageById(userMessageId)
        val resolvedImageTarget =
            if (historyMessages != null) {
                resolveImageTargetFromHistory(historyMessages, userMessageId)
            } else {
                messageRepository.resolveLatestImageBearingUserMessage(chatId, userMessageId)
            }
        val activeVisionCapable = config?.isMultimodal == true
        val apiVisionConfigured = visionConfig?.isLocal == false && visionConfig.isMultimodal
        val hasImageContext = resolvedImageTarget != null
        val imageHandling =
            when {
                hasImageContext && activeVisionCapable -> ChatImageHandling.DIRECT
                hasImageContext && apiVisionConfigured && !activeVisionCapable -> ChatImageHandling.TOOL
                else -> ChatImageHandling.NONE
            }
        val reasoningBudget = resolveLocalReasoningBudget(config)

        val coreMemories = memoriesRepository.getCoreMemories()
        val embedding = if (prompt.isNotBlank()) embeddingEnginePort.getEmbedding(prompt) else null
        val retrievedMemories =
            if (embedding != null) {
                memoriesRepository.searchMemories(
                    queryVector = embedding,
                    limit = MemoryRetrievalPolicy.CHAT_RETRIEVAL_LIMIT,
                    maxDistance = MemoryRetrievalPolicy.MAX_L2_DISTANCE,
                    excludeCategories = MemoryRetrievalPolicy.CHAT_EXCLUDED_CATEGORIES,
                )
            } else {
                emptyList()
            }

        val intentDecision =
            ToolIntentActivationPolicy.resolve(
                prompt = prompt,
                embedding = embedding,
                settings = settings,
                classifier = searchIntentClassifier,
            )

        var preRetrievalSources = emptyList<WebSearchSource>()

        val (retrievedSearchResults, retrievedXSearchResults) =
            coroutineScope {
                val webDeferred =
                    async {
                        if (intentDecision.runWebPreRetrieval) {
                            // Delegation is observable to the injected classifier;
                            // the probability value itself is not consumed here.
                            searchIntentClassifier.getSearchIntentProbability(embedding!!)
                            try {
                                val argumentsJson =
                                    Json.encodeToString(
                                        buildJsonObject {
                                            put("query", prompt)
                                        },
                                    )
                                val searchRequest =
                                    ToolCallRequest(
                                        toolName = ToolDefinition.WEB_SEARCH.name,
                                        argumentsJson = argumentsJson,
                                        provider = config?.apiProvider?.name ?: "local",
                                        modelType = modelType,
                                        chatId = chatId,
                                        userMessageId = userMessageId,
                                        assistantMessageId = assistantMessageId,
                                    )
                                val searchResult = toolExecutor.execute(searchRequest)
                                val webSources = WebSearchResultParser.parse(assistantMessageId, searchResult.resultJson)
                                webSources to searchResult.resultJson
                            } catch (_: Exception) {
                                // Degraded: pre-retrieval source unavailable this turn.
                                emptyList<WebSearchSource>() to null
                            }
                        } else {
                            emptyList<WebSearchSource>() to null
                        }
                    }

                val xDeferred =
                    async {
                        if (!xSearchConfigured) return@async emptyList<WebSearchSource>() to null

                        val tokens = prompt.split(Regex("\\s+"))
                        val matchedUrl = tokens.firstOrNull { X_STATUS_URL_REGEX.containsMatchIn(it) }?.trimEnd('.', ',', ';', '?', '!')

                        val heuristicNonSearch = SearchIntentPolicy.isHeuristicNonSearchPrompt(prompt)
                        val researchBypass = SearchIntentPolicy.hasConcurrentResearchIntent(prompt)
                        val classifierSaysSearch =
                            embedding != null &&
                                searchIntentClassifier.requiresSearch(embedding, SearchIntentPolicy.PRE_RETRIEVAL_THRESHOLD)
                        val requiresXSearch = xSearchConfigured && classifierSaysSearch && !(heuristicNonSearch && !researchBypass)

                        if (matchedUrl != null) {
                            try {
                                val argumentsJson =
                                    Json.encodeToString(
                                        buildJsonObject {
                                            put("tweet_url", matchedUrl)
                                        },
                                    )
                                val threadRequest =
                                    ToolCallRequest(
                                        toolName = ToolDefinition.X_GET_THREAD.name,
                                        argumentsJson = argumentsJson,
                                        provider = config?.apiProvider?.name ?: "local",
                                        modelType = modelType,
                                        chatId = chatId,
                                        userMessageId = userMessageId,
                                        assistantMessageId = assistantMessageId,
                                    )
                                val threadResult = toolExecutor.execute(threadRequest)
                                val xSources = WebSearchResultParser.parse(assistantMessageId, threadResult.resultJson)
                                xSources to threadResult.resultJson
                            } catch (_: Exception) {
                                // Degraded: pre-retrieval source unavailable this turn.
                                emptyList<WebSearchSource>() to null
                            }
                        } else if (intentDecision.activateSearchX || requiresXSearch) {
                            try {
                                val deriveUseCase =
                                    com.browntowndev.enclave.application.usecase.inference
                                        .DeriveXSearchParamsFromPromptUseCase()
                                val deriveResult = deriveUseCase(prompt)
                                val params = deriveResult.params
                                if (params != null) {
                                    val argumentsJson = buildXSearchArgumentsJson(params)
                                    val searchRequest =
                                        ToolCallRequest(
                                            toolName = ToolDefinition.X_SEARCH.name,
                                            argumentsJson = argumentsJson,
                                            provider = config?.apiProvider?.name ?: "local",
                                            modelType = modelType,
                                            chatId = chatId,
                                            userMessageId = userMessageId,
                                            assistantMessageId = assistantMessageId,
                                        )
                                    val searchResult = toolExecutor.execute(searchRequest)
                                    val xSources = WebSearchResultParser.parse(assistantMessageId, searchResult.resultJson)
                                    xSources to searchResult.resultJson
                                } else {
                                    emptyList<WebSearchSource>() to null
                                }
                            } catch (_: Exception) {
                                // Degraded: pre-retrieval source unavailable this turn.
                                emptyList<WebSearchSource>() to null
                            }
                        } else {
                            emptyList<WebSearchSource>() to null
                        }
                    }

                val webRes = webDeferred.await()
                val xRes = xDeferred.await()
                preRetrievalSources = webRes.first + xRes.first
                webRes.second to xRes.second
            }

        val strategy =
            when {
                config?.isLocal == true ->
                    when (config.localModelFormat) {
                        ModelFileFormat.LITERTLM, ModelFileFormat.LITERT_ALIAS -> ToolCallStrategy.LITE_RT_NATIVE
                        ModelFileFormat.GGUF -> ToolCallStrategy.JSON_XML_ENVELOPE
                        ModelFileFormat.BIN,
                        ModelFileFormat.ONNX,
                        ModelFileFormat.SAFETENSORS,
                        ModelFileFormat.TXT,
                        -> ToolCallStrategy.JSON_XML_ENVELOPE
                        null -> ToolCallStrategy.JSON_XML_ENVELOPE
                    }
                config?.isLocal == false -> ToolCallStrategy.SDK_NATIVE
                else -> ToolCallStrategy.JSON_XML_ENVELOPE
            }

        val toolingEnabled = true // Memory tools are always available
        val imageAssignment = defaultModelRepository.getDefault(ModelType.IMAGE_GENERATION)
        val imageTool =
            when {
                imageAssignment?.mediaProviderId != null -> {
                    val provider = mediaProviderRepository.getMediaProvider(checkNotNull(imageAssignment.mediaProviderId))
                    mediaToolDefinitionFactory.buildImageToolDefinition(provider?.provider?.name)
                }
                // Local on-device image generation (e.g. Bonsai) has no media provider; the
                // generate_image tool stays available so chat can still trigger generation.
                imageAssignment?.localConfigId != null ->
                    mediaToolDefinitionFactory.buildImageToolDefinition(null)
                else -> null
            }

        val videoAssignment = defaultModelRepository.getDefault(ModelType.VIDEO_GENERATION)
        val videoTool =
            if (videoAssignment?.mediaProviderId != null) {
                val provider = mediaProviderRepository.getMediaProvider(checkNotNull(videoAssignment.mediaProviderId))
                if (getProviderCapabilitiesUseCase(provider?.provider?.name).supportsVideo) {
                    mediaToolDefinitionFactory.buildVideoToolDefinition(provider?.provider?.name)
                } else {
                    null
                }
            } else {
                null
            }

        val musicAssignment = defaultModelRepository.getDefault(ModelType.MUSIC_GENERATION)
        val musicTool =
            if (musicAssignment?.mediaProviderId != null) {
                mediaToolDefinitionFactory.buildMusicToolDefinition()
            } else {
                null
            }

        val rawIntentActivatedNames =
            buildSet {
                if (intentDecision.activateArtifactTools) {
                    add(ToolDefinition.START_ARTIFACT.name)
                    add(ToolDefinition.APPEND_BLOCKS.name)
                    add(ToolDefinition.SEARCH_CURRENT_ARTIFACT.name)
                }
                if (intentDecision.activateSearchX) {
                    add(ToolDefinition.X_SEARCH.name)
                }
            }

        monotonicToolActivation.recordActivation(chatId, rawIntentActivatedNames)
        val sessionActivatedNames = monotonicToolActivation.activatedNames(chatId)

        val eligibleTools =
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
                    add(ToolDefinition.X_GET_THREAD)
                    add(ToolDefinition.X_TRENDING)
                    add(ToolDefinition.X_USER_TWEETS)
                    add(ToolDefinition.X_MENTION_SEARCH)
                }
                imageTool?.takeIf { it.name.isNotBlank() }?.let { add(it) }
                videoTool?.takeIf { it.name.isNotBlank() }?.let { add(it) }
                musicTool?.takeIf { it.name.isNotBlank() }?.let { add(it) }
            }

        val toolCatalog =
            buildToolCatalog(
                eligibleTools = eligibleTools,
                sessionActivatedNames = sessionActivatedNames,
            )

        val activeToolNames =
            resolvePreloadedActiveToolNames(
                webSearchConfigured = webSearchConfigured,
                xSearchConfigured = xSearchConfigured,
                imageHandling = imageHandling,
                sessionActivatedNames = sessionActivatedNames,
            )
        val activeTools =
            eligibleTools.filter { tool ->
                tool.name in activeToolNames
            }
        val toolSearchIndex = resolveToolSearchIndex(toolingEnabled = toolingEnabled, toolCatalog = toolCatalog)

        val composedPrompts =
            composeInferencePrompts(
                toolingEnabled = toolingEnabled,
                configSystemPrompt = config?.systemPrompt,
                toolCatalog = toolCatalog,
                activeTools = activeTools,
                chatId = chatId.value,
                strategy = strategy,
                coreMemories = coreMemories,
                retrievedMemories = retrievedMemories,
                retrievedSearchResults = retrievedSearchResults,
                retrievedXSearchResults = retrievedXSearchResults,
                isLocal = config?.isLocal == true,
                contextWindow = config?.contextWindow,
            )

        return PreparedChatInferenceRequest(
            prompt =
                prepareChatPrompt(
                    prompt = promptWithTemporalMetadata(prompt),
                    hasImageContext = hasImageContext,
                    imageHandling = imageHandling,
                    fileAttachments = userMessage?.content?.fileAttachments ?: emptyList(),
                ),
            preRetrievalSources = preRetrievalSources,
            preRetrievalXResultJson = retrievedXSearchResults,
            options =
                buildGenerationOptions(
                    reasoningBudget = reasoningBudget,
                    modelType = modelType,
                    config = config,
                    composedPrompts = composedPrompts,
                    imageHandling = imageHandling,
                    resolvedImageUris = resolvedImageTarget?.imageUris.orEmpty(),
                    toolingEnabled = toolingEnabled,
                    toolCatalog = toolCatalog,
                    activeTools = activeTools,
                    toolSearchIndex = toolSearchIndex,
                    strategy = strategy,
                    chatId = chatId,
                    userMessageId = userMessageId,
                    assistantMessageId = assistantMessageId,
                ).copy(
                    hasUntrustedContext =
                        preRetrievalSources.isNotEmpty() ||
                            userMessage?.content?.fileAttachments?.isNotEmpty() == true,
                ),
        )
    }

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
        val formattedTime = dateTimeFormatter.format(java.time.Instant.now())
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

    // Mirrors MessageReadCoordinator.resolveLatestImageBearingUserMessage
    // resolution rules against an already-loaded turn snapshot (ENC-641).
    private fun resolveImageTargetFromHistory(
        history: List<Message>,
        currentUserMessageId: MessageId,
    ): ResolvedImageTarget? {
        val current = history.firstOrNull { it.id == currentUserMessageId }
        val target =
            if (current != null && current.content.imageUris.isNotEmpty()) {
                current
            } else {
                history
                    .filter { it.role == Role.USER && it.content.imageUris.isNotEmpty() && it.id != currentUserMessageId }
                    .maxByOrNull { it.createdAt ?: 0L }
            }
        return target?.let { ResolvedImageTarget(userMessageId = it.id, imageUris = it.content.imageUris) }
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

        private val X_STATUS_URL_REGEX =
            Regex(
                """https?://(?:www\.)?(?:x|twitter)\.com/[a-zA-Z0-9_]+/status/(\d+)""",
                RegexOption.IGNORE_CASE,
            )

        fun parseTweetIdFromUrl(tweetUrlOrId: String): String {
            val match = X_STATUS_URL_REGEX.find(tweetUrlOrId)
            if (match != null) {
                return match.groupValues[1]
            }
            // Fallback if it is already just the numeric ID or something else
            val numericOnly = tweetUrlOrId.filter { it.isDigit() }
            return numericOnly.takeIf { it.isNotEmpty() } ?: tweetUrlOrId
        }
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

// Application synthesizes X-search argument JSON with a JsonObject builder
// (ENC-686): non-null fields in declaration order, defaults included,
// nulls omitted — the former domain argument-encoding shape.
private fun buildXSearchArgumentsJson(params: XSearchParams): String =
    buildJsonObject {
        params.keywords?.let { put("keywords", buildJsonArray { it.forEach { v -> add(JsonPrimitive(v)) } }) }
        params.any_keywords?.let { put("any_keywords", buildJsonArray { it.forEach { v -> add(JsonPrimitive(v)) } }) }
        params.exclude_keywords?.let {
            put("exclude_keywords", buildJsonArray { it.forEach { v -> add(JsonPrimitive(v)) } })
        }
        params.phrases?.let { put("phrases", buildJsonArray { it.forEach { v -> add(JsonPrimitive(v)) } }) }
        params.hashtags?.let { put("hashtags", buildJsonArray { it.forEach { v -> add(JsonPrimitive(v)) } }) }
        params.mentions?.let { put("mentions", buildJsonArray { it.forEach { v -> add(JsonPrimitive(v)) } }) }
        params.from_user?.let { put("from_user", it) }
        params.to_user?.let { put("to_user", it) }
        put("has_geo", params.has_geo)
        put("has_media", params.has_media)
        params.place_country?.let { put("place_country", it) }
        put("has_images", params.has_images)
        put("has_videos", params.has_videos)
        put("has_links", params.has_links)
        params.language?.let { put("language", it) }
        put("sort_order", params.sort_order.name)
        put("include_replies", params.include_replies)
        params.query?.let { put("query", it) }
    }.toString()

private object DummySearchIntentClassifier : SearchIntentClassifierPort {
    override fun requiresSearch(
        embedding: FloatArray,
        threshold: Float,
    ): Boolean = false

    override fun getSearchIntentProbability(embedding: FloatArray): Float = 0.0f
}

private object DummyToolExecutor : ToolExecutorPort {
    override suspend fun execute(request: ToolCallRequest): ToolExecutionResult = ToolExecutionResult(request.toolName, "{}")
}
