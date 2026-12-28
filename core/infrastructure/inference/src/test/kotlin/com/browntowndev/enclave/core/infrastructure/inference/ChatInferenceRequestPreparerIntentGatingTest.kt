package com.browntowndev.enclave.core.infrastructure.inference
import com.browntowndev.enclave.application.usecase.chat.ChatInferenceRequestPreparer
import com.browntowndev.enclave.application.usecase.chat.TurnContextContributors
import com.browntowndev.enclave.application.usecase.chat.TurnContextDependencies

import com.browntowndev.enclave.domain.util.SystemClock

import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.core.testing.FakeCacEffectiveEndpointPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeMediaToolDefinitionFactoryPort
import com.browntowndev.enclave.core.testing.FakeMemoriesPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeSearchIntentClassifier
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import com.browntowndev.enclave.application.port.inference.SearchIntentClassifierPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.infrastructure.inference.SearchToolPromptComposer
import com.browntowndev.enclave.core.testing.FakeMonotonicToolActivationPort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import com.browntowndev.enclave.core.testing.FakeEntitlementPort

class ChatInferenceRequestPreparerIntentGatingTest {
    @Test
    fun `IGTA-02 search_x_recent preloaded when X search configured`() =
        runTest {
            val classifier =
                FakeSearchIntentClassifier().apply {
                    probability = 0.9f
                    requiresSearchResult = true
                }

            val request =
                preparer(classifier = classifier)
                    .invoke(
                        prompt = "What are the latest headlines about the election?",
                        chatId = ChatId("chat"),
                        userMessageId = MessageId("user"),
                        assistantMessageId = MessageId("assistant"),
                        modelType = ModelType.DEFAULT,
                    )

            // search_x_recent is preloaded on par with web_search whenever X search is configured,
            // so it is always active (and PRELOADED in the catalog) rather than intent-activated.
            // This keeps the wire tools[] block stable from turn 1 for prompt-cache reuse.
            assertTrue(request.options.activeTools.any { it.name == "search_x_recent" })
            assertEquals(
                ToolDisclosureMode.PRELOADED,
                request.options.toolCatalog
                    .single { it.name == "search_x_recent" }
                    .disclosureMode,
            )
        }

    @Test
    fun `IGTA-03 X search disabled prevents search_x_recent activation`() =
        runTest {
            val classifier =
                FakeSearchIntentClassifier().apply {
                    probability = 0.9f
                    requiresSearchResult = true
                }

            val request =
                preparer(
                    classifier = classifier,
                    settings =
                        configuredWebAndX().copy(
                            xSearchEnabled = false,
                            xApiKeyPresent = false,
                        ),
                ).invoke(
                    prompt = "Latest breaking news on X",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            assertFalse(request.options.activeTools.any { it.name == "search_x_recent" })
        }

    @Test
    fun `IGTA-04 artifact intent activates trio on export phrasing without search`() =
        runTest {
            val classifier =
                FakeSearchIntentClassifier().apply {
                    requiresSearchResult = true
                }

            val request =
                preparer(classifier = classifier)
                    .invoke(
                        prompt = "Export this conversation as a markdown artifact",
                        chatId = ChatId("chat"),
                        userMessageId = MessageId("user"),
                        assistantMessageId = MessageId("assistant"),
                        modelType = ModelType.DEFAULT,
                    )

            val activeNames = request.options.activeTools.map { it.name }
            assertTrue(activeNames.contains("start_artifact"))
            assertTrue(activeNames.contains("append_blocks"))
            assertTrue(activeNames.contains("search_current_artifact"))
            // search_x_recent is preloaded (X configured), so it is present independent of the
            // artifact-only intent path. The point of this test — artifact trio active, no proactive
            // web search results — is carried by the prompt/volatile-context assertions below.
            assertTrue(activeNames.contains("search_x_recent"))
            assertTrue(
                request.options.systemPrompt == null ||
                    !request.options.systemPrompt!!.contains("# RELEVANT WEB SEARCH RESULTS:"),
            )
            assertTrue(request.options.volatileTurnContext.isNullOrBlank())
        }

    @Test
    fun `IGTA-05 combined prompt activates artifact and search tools with web pre-retrieval`() =
        runTest {
            val classifier =
                FakeSearchIntentClassifier().apply {
                    probability = 0.9f
                    requiresSearchResult = true
                }
            val executor =
                FakeToolExecutor().apply {
                    resultJson = """{"results":[{"title":"T","content":"Fixture search body"}]}"""
                }

            val request =
                preparer(classifier = classifier, toolExecutor = executor)
                    .invoke(
                        prompt = "Research current mortgage rates and write a PDF report",
                        chatId = ChatId("chat"),
                        userMessageId = MessageId("user"),
                        assistantMessageId = MessageId("assistant"),
                        modelType = ModelType.DEFAULT,
                    )

            val activeNames = request.options.activeTools.map { it.name }
            assertTrue(activeNames.contains("start_artifact"))
            assertTrue(activeNames.contains("search_x_recent"))
            assertFalse(request.options.systemPrompt!!.contains("# RELEVANT WEB SEARCH RESULTS:"))
            assertTrue(request.options.volatileTurnContext!!.contains("# RELEVANT WEB SEARCH RESULTS:"))
            assertTrue(request.options.volatileTurnContext!!.contains("Fixture search body"))
        }

    @Test
    fun `IGTA-06 heuristic non-search artifact prompt skips web pre-retrieval`() =
        runTest {
            val classifier =
                FakeSearchIntentClassifier().apply {
                    requiresSearchResult = true
                }
            val executor = FakeToolExecutor()

            val request =
                preparer(classifier = classifier, toolExecutor = executor)
                    .invoke(
                        prompt = "I want this as an artifact that I can export",
                        chatId = ChatId("chat"),
                        userMessageId = MessageId("user"),
                        assistantMessageId = MessageId("assistant"),
                        modelType = ModelType.DEFAULT,
                    )

            assertTrue(request.options.activeTools.any { it.name == "start_artifact" })
            assertTrue(executor.executedRequests.isEmpty())
            assertEquals(0, classifier.probabilityCallCount)
        }

    @Test
    fun `IGTA-07 search_x_recent preloaded even when classifier probability is low`() =
        runTest {
            val classifier =
                FakeSearchIntentClassifier().apply {
                    probability = 0.1f
                    requiresSearchResult = false
                }

            val request =
                preparer(classifier = classifier)
                    .invoke(
                        prompt = "Tell me today's weather in Boston",
                        chatId = ChatId("chat"),
                        userMessageId = MessageId("user"),
                        assistantMessageId = MessageId("assistant"),
                        modelType = ModelType.DEFAULT,
                    )

            // X exposure is no longer gated on the search-intent classifier: search_x_recent is
            // preloaded whenever X search is configured, so it stays in the active set even when the
            // classifier says no search is needed. (Proactive X pre-retrieval is still intent-gated.)
            assertTrue(request.options.activeTools.any { it.name == "search_x_recent" })
        }

    @Test
    fun `IGTA-13 search_x_recent preloaded on its own toggle independent of web searchEnabled`() =
        runTest {
            val classifier =
                FakeSearchIntentClassifier().apply {
                    requiresSearchResult = true
                }

            val request =
                preparer(
                    classifier = classifier,
                    settings =
                        SettingsData(
                            searchEnabled = false,
                            tavilyKeyPresent = true,
                            xSearchEnabled = true,
                            xApiKeyPresent = true,
                        ),
                ).invoke(
                    prompt = "Trending topics on X",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            // X search is configured by its own toggle + key (isXSearchSkillConfigured), independent
            // of the web searchEnabled master toggle. search_x_recent is therefore preloaded, while
            // web tools stay absent because web search is not configured.
            assertTrue(request.options.activeTools.any { it.name == "search_x_recent" })
            assertFalse(request.options.toolCatalog.any { it.name == "web_search" })
        }

    @Test
    fun `IGTA-16 missing Tavily key hides web tools and skips classifier`() =
        runTest {
            val classifier =
                FakeSearchIntentClassifier().apply {
                    requiresSearchResult = true
                }

            val request =
                preparer(
                    classifier = classifier,
                    settings =
                        SettingsData(
                            searchEnabled = true,
                            searchProvider = SearchProvider.TAVILY,
                            tavilyKeyPresent = false,
                        ),
                ).invoke(
                    prompt = "What are today's mortgage rates?",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            val catalogNames = request.options.toolCatalog.map { it.name }
            val activeNames = request.options.activeTools.map { it.name }
            assertFalse(catalogNames.contains("web_search"))
            assertFalse(catalogNames.contains("web_extract"))
            assertFalse(activeNames.contains("web_search"))
            assertEquals(0, classifier.probabilityCallCount)
            assertTrue(
                request.options.systemPrompt == null ||
                    !request.options.systemPrompt!!.contains("# RELEVANT WEB SEARCH RESULTS:"),
            )
        }

    @Test
    fun `IGTA-17 missing X API key omits search_x_recent from catalog`() =
        runTest {
            val classifier =
                FakeSearchIntentClassifier().apply {
                    probability = 0.9f
                    requiresSearchResult = true
                }

            val request =
                preparer(
                    classifier = classifier,
                    settings =
                        configuredWebAndX().copy(xApiKeyPresent = false),
                ).invoke(
                    prompt = "What is trending on X right now?",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            assertFalse(request.options.toolCatalog.any { it.name == "search_x_recent" })
            assertFalse(request.options.activeTools.any { it.name == "search_x_recent" })
        }

    @Test
    fun `IGTA-18 web-only configuration runs classifier but never activates X`() =
        runTest {
            val classifier =
                FakeSearchIntentClassifier().apply {
                    probability = 0.9f
                    requiresSearchResult = true
                }
            val executor =
                FakeToolExecutor().apply {
                    resultJson = """{"results":[{"title":"T","content":"Fixture search body"}]}"""
                }

            val request =
                preparer(
                    classifier = classifier,
                    toolExecutor = executor,
                    settings =
                        SettingsData(
                            searchEnabled = true,
                            tavilyKeyPresent = true,
                            xSearchEnabled = false,
                            xApiKeyPresent = false,
                        ),
                ).invoke(
                    prompt = "Latest headlines about the election",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            assertTrue(request.options.activeTools.any { it.name == "web_search" })
            assertFalse(request.options.activeTools.any { it.name == "search_x_recent" })
            assertFalse(request.options.toolCatalog.any { it.name == "search_x_recent" })
            assertFalse(request.options.systemPrompt!!.contains("# RELEVANT WEB SEARCH RESULTS:"))
            assertTrue(request.options.volatileTurnContext!!.contains("# RELEVANT WEB SEARCH RESULTS:"))
        }

    @Test
    fun `MUT-01 search_x_recent preloaded into active set when X configured regardless of search intent`() =
        runTest {
            val classifier =
                FakeSearchIntentClassifier().apply {
                    requiresSearchResult = false
                }

            val request =
                preparer(classifier = classifier)
                    .invoke(
                        prompt = "Summarize this paragraph for me",
                        chatId = ChatId("chat"),
                        userMessageId = MessageId("user"),
                        assistantMessageId = MessageId("assistant"),
                        modelType = ModelType.DEFAULT,
                    )

            assertTrue(
                request.options.activeTools.any { it.name == "search_x_recent" },
                "search_x_recent must be preloaded when X search is configured",
            )
            assertTrue(
                request.options.activeTools.map { it.name }.containsAll(ToolDefinition.X_COMPANION_TOOL_NAME_SET),
                "X companion family must attach atomically upfront",
            )
        }

    @Test
    fun `MUT-02 artifact tools active while search path blocked`() =
        runTest {
            val classifier =
                FakeSearchIntentClassifier().apply {
                    requiresSearchResult = false
                }

            val request =
                preparer(classifier = classifier)
                    .invoke(
                        prompt = "Draft a PDF summary of our meeting notes",
                        chatId = ChatId("chat"),
                        userMessageId = MessageId("user"),
                        assistantMessageId = MessageId("assistant"),
                        modelType = ModelType.DEFAULT,
                    )

            val activeNames = request.options.activeTools.map { it.name }
            assertTrue(activeNames.contains("start_artifact"))
            assertTrue(activeNames.contains("append_blocks"))
            assertTrue(activeNames.contains("search_current_artifact"))
            // search_x_recent is preloaded (X configured); the "search path blocked" guarantee this
            // test cares about is the absence of proactive web search results, asserted below.
            assertTrue(activeNames.contains("search_x_recent"))
            assertTrue(
                request.options.systemPrompt == null ||
                    !request.options.systemPrompt!!.contains("# RELEVANT WEB SEARCH RESULTS:"),
            )
        }

    @Test
    fun `IGTA-15 preparer sets activeTools for local LiteRT model when artifact intent fires`() =
        runTest {
            val litertConfig =
                ActiveModelConfiguration(
                    modelId = "test",
                    id = LocalModelConfigurationId("test"),
                    isLocal = true,
                    name = "Test",
                    systemPrompt = "Be concise.",
                    temperature = 0.7,
                    topK = 40,
                    topP = 0.9,
                    maxTokens = 512,
                    contextWindow = 4096,
                    thinkingEnabled = false,
                    isMultimodal = false,
                    minP = 0.05,
                    repetitionPenalty = 1.1,
                    localModelFormat = ModelFileFormat.LITERTLM,
                )

            val request =
                preparer(
                    fastConfig = litertConfig,
                ).invoke(
                    prompt = "Generate a markdown document summarizing this chat",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            assertEquals(ToolCallStrategy.LITE_RT_NATIVE, request.options.toolCallStrategy)
            assertTrue(request.options.activeTools.any { it.name == "start_artifact" })
        }

    private fun cacConfigured(): SettingsData =
        configuredWebAndX().copy(
            cacConfig = CacConfig(),
            cacPasswordPresent = true,
        )

    @Test
    fun `coding prompt with CAC configured intent-activates the full family`() =
        runTest {
            val request =
                preparer(
                    settings = cacConfigured(),
                    entitlementPort =
                        FakeEntitlementPort(
                            com.browntowndev.enclave.domain.model.entitlement.EntitlementState.Entitled(),
                        ),
                    fastConfig = fastTextConfig().copy(isLocal = false),
                )
                    .invoke(
                        prompt = "start a remote coding session in a sandbox",
                        chatId = ChatId("chat"),
                        userMessageId = MessageId("user"),
                        assistantMessageId = MessageId("assistant"),
                        modelType = ModelType.DEFAULT,
                    )

            val activeNames = request.options.activeTools.map { it.name }
            ToolDefinition.CODING_TOOL_NAMES.forEach { name ->
                assertTrue(name in activeNames, "$name should be active: $activeNames")
                assertEquals(
                    ToolDisclosureMode.PRELOADED,
                    request.options.toolCatalog.single { it.name == name }.disclosureMode,
                    "$name disclosure mode",
                )
            }
        }

    @Test
    fun `coding prompt without CAC leaves the family absent`() =
        runTest {
            val request =
                preparer(settings = configuredWebAndX())
                    .invoke(
                        prompt = "start a remote coding session in a sandbox",
                        chatId = ChatId("chat"),
                        userMessageId = MessageId("user"),
                        assistantMessageId = MessageId("assistant"),
                        modelType = ModelType.DEFAULT,
                    )

            assertFalse(request.options.toolCatalog.any { it.name in ToolDefinition.CODING_TOOL_NAMES })
            assertFalse(request.options.activeTools.any { it.name in ToolDefinition.CODING_TOOL_NAMES })
        }

    @Test
    fun `non-coding prompt with CAC configured preloads full coding family atomically from turn 1`() =
        runTest {
            val request =
                preparer(
                    settings = cacConfigured(),
                    entitlementPort =
                        FakeEntitlementPort(
                            com.browntowndev.enclave.domain.model.entitlement.EntitlementState.Entitled(),
                        ),
                    fastConfig = fastTextConfig().copy(isLocal = false),
                )
                    .invoke(
                        prompt = "what is the weather today",
                        chatId = ChatId("chat"),
                        userMessageId = MessageId("user"),
                        assistantMessageId = MessageId("assistant"),
                        modelType = ModelType.DEFAULT,
                    )

            val activeNames = request.options.activeTools.map { it.name }
            assertTrue(activeNames.containsAll(ToolDefinition.CODING_TOOL_NAME_SET))
            assertEquals(
                ToolDisclosureMode.PRELOADED,
                request.options.toolCatalog
                    .single { it.name == "start_coding_session" }
                    .disclosureMode,
            )
            assertEquals(
                ToolDisclosureMode.PRELOADED,
                request.options.toolCatalog
                    .single { it.name == "list_coding_environments" }
                    .disclosureMode,
            )
        }

    private fun configuredWebAndX(): SettingsData =
        SettingsData(
            searchEnabled = true,
            tavilyKeyPresent = true,
            xSearchEnabled = true,
            xApiKeyPresent = true,
        )

    private fun preparer(
        classifier: SearchIntentClassifierPort = FakeSearchIntentClassifier(),
        toolExecutor: ToolExecutorPort = FakeToolExecutor(),
        settings: SettingsData = configuredWebAndX(),
        fastConfig: ActiveModelConfiguration = fastTextConfig(),
        entitlementPort: FakeEntitlementPort = FakeEntitlementPort(),
    ): ChatInferenceRequestPreparer {
        val toolArgumentsCodecPort = FakeToolArgumentsCodecPort()
        val memoriesRepository = FakeMemoriesPort()
        val activeModelProvider =
            FakeActiveModelProvider(configuration = fastConfig).apply {
                configurationsByType[ModelType.VISION] = null
            }
        val messageRepository =
            FakeMessagePort(
                initial =
                    listOf(
                        Message(
                            id = MessageId("user"),
                            chatId = ChatId("chat"),
                            content = Content(text = ""),
                        ),
                    ),
            )
        val defaultModelRepository = FakeDefaultModelPort()
        val turnContextDependencies =
            TurnContextDependencies(
                memoriesRepository = memoriesRepository,
                toolArgumentsCodecPort = toolArgumentsCodecPort,
                toolExecutor = toolExecutor,
                searchIntentClassifier = classifier,
                activeModelProvider = activeModelProvider,
                messageRepository = messageRepository,
                defaultModelRepository = defaultModelRepository,
                mediaProviderRepository = FakeMediaProviderPort(),
                mediaToolDefinitionFactoryPort = FakeMediaToolDefinitionFactoryPort(),
                getProviderCapabilitiesUseCase = GetProviderCapabilitiesUseCase(),
            )
        return ChatInferenceRequestPreparer(
            turnContextDependencies = turnContextDependencies,
            monotonicToolActivation = FakeMonotonicToolActivationPort(),
            settingsRepository = FakeSettingsPort(initial = settings),
            entitlementPort = entitlementPort,
            cacEffectiveEndpointPort =
                FakeCacEffectiveEndpointPort(
                    endpointUrl = "https://daemon.example.com/mcp",
                ),
            embeddingEnginePort = FakeEmbeddingEngine(),
            promptComposer = SearchToolPromptComposer(),
            searchIntentClassifier = classifier,
            turnContextContributors =
                TurnContextContributors.defaults(dependencies = turnContextDependencies),
            clock = SystemClock(),)
    }

    private fun fastTextConfig(): ActiveModelConfiguration =
        ActiveModelConfiguration(
            modelId = "test",
            id = LocalModelConfigurationId("test"),
            isLocal = true,
            name = "Test",
            systemPrompt = "Be concise.",
            temperature = 0.7,
            topK = 40,
            topP = 0.9,
            maxTokens = 512,
            contextWindow = 4096,
            thinkingEnabled = false,
            isMultimodal = false,
            minP = 0.05,
            repetitionPenalty = 1.1,
            localModelFormat = ModelFileFormat.GGUF,
        )
}
