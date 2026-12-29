package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.util.SystemClock

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.testing.FakeCacEffectiveEndpointPort
import com.browntowndev.enclave.core.testing.FakePromptComposer
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeMediaToolDefinitionFactoryPort
import com.browntowndev.enclave.core.testing.FakeMemoriesPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeMonotonicToolActivationPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.ResolvedImageTarget
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode
import com.browntowndev.enclave.domain.model.inference.ToolSearchThresholds
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import com.browntowndev.enclave.core.testing.FakeEntitlementPort

class ChatInferenceRequestPreparerToolSearchTest {
    @Test
    fun `TSD-01 preparer preloads search_tools and excludes disclose_tool_schemas`() =
        runTest {
            val preparer = preparer(searchEnabled = true, imageTarget = null)

            val request =
                preparer(
                    prompt = "Hello",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            assertAll(
                {
                    assertEquals(
                        listOf("tool_discovery_tool", "read_context_reference", "web_search", "web_extract"),
                        request.options.activeTools.map { it.name },
                    )
                },
                {
                    assertFalse(
                        request.options.toolCatalog
                            .map { it.name }
                            .contains("disclose_tool_schemas"),
                    )
                },
                {
                    assertTrue(
                        request.options.toolCatalog
                            .map { it.name }
                            .contains("append_blocks"),
                    )
                },
                { assertNotNull(request.options.toolSearchIndex) },
                {
                    assertEquals(
                        ToolDisclosureMode.PRELOADED,
                        request.options.toolCatalog
                            .single { it.name == "web_search" }
                            .disclosureMode,
                    )
                },
                {
                    assertEquals(
                        ToolDisclosureMode.DISCLOSE_ON_DEMAND,
                        request.options.toolCatalog
                            .single { it.name == "append_blocks" }
                            .disclosureMode,
                    )
                },
            )
        }

    @Test
    fun `library tools enter catalog with hint on both document paths`() =
        runTest {
            listOf(false, true).forEach { cacConfigured ->
                val request =
                    preparer(searchEnabled = true, imageTarget = null, cacConfigured = cacConfigured, isLocalModel = false)(
                        prompt = "Hello",
                        chatId = ChatId("chat"),
                        userMessageId = MessageId("user"),
                        assistantMessageId = MessageId("assistant"),
                        modelType = ModelType.DEFAULT,
                    )

                assertAll(
                    {
                        assertTrue(
                            request.options.toolCatalog
                                .map { it.name }
                                .containsAll(ToolDefinition.LIBRARY_TOOL_NAME_SET),
                            "catalog must contain library anchors (cacConfigured=$cacConfigured)",
                        )
                    },
                    {
                        // The fake composer never renders hints; familiesIn is
                        // the exact gate the real composer renders from.
                        val gated =
                            com.browntowndev.enclave.domain.model.inference.ToolFamily
                                .familiesIn(request.options.toolCatalog)
                        assertEquals(
                            ToolDefinition.LIBRARY_TOOL_NAME_SET,
                            gated.firstOrNull { it.first == com.browntowndev.enclave.domain.model.inference.ToolFamily.LIBRARY }?.second,
                            "library family must gate on with all anchors (cacConfigured=$cacConfigured)",
                        )
                    },
                )
            }
        }

    @Test
    fun `TSD-20 read_context_reference is preloaded for prompt-cache prefix stability`() =
        runTest {
            val request =
                preparer(searchEnabled = true, imageTarget = null)(
                    prompt = "Hello",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            assertAll(
                {
                    assertTrue(
                        request.options.toolCatalog
                            .map { it.name }
                            .contains("read_context_reference"),
                    )
                },
                {
                    // Preloaded from turn 1 so its first mid-session spill activation does not
                    // insert a new tool into the wire tools[] block and bust the whole cache prefix.
                    assertTrue(
                        request.options.activeTools
                            .map { it.name }
                            .contains("read_context_reference"),
                    )
                },
            )
        }

    @Test
    fun `TSD-21 web tools omitted when web skill not configured`() =
        runTest {
            val request =
                preparer(searchEnabled = false, imageTarget = null)(
                    prompt = "Hello",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            assertAll(
                {
                    assertFalse(
                        request.options.toolCatalog
                            .map { it.name }
                            .contains("web_search"),
                    )
                },
                {
                    assertEquals(
                        listOf("tool_discovery_tool", "read_context_reference"),
                        request.options.activeTools.map { it.name },
                    )
                },
            )
        }

    @Test
    fun `TSD-22 attached_image_inspect preloaded only for image tool path`() =
        runTest {
            val toolPathRequest =
                preparer(
                    searchEnabled = true,
                    imageTarget =
                        ResolvedImageTarget(
                            userMessageId = MessageId("user"),
                            imageUris = listOf("file:///tmp/tool.jpg"),
                        ),
                    visionConfig = apiVisionConfig(),
                )(
                    prompt = "Inspect the attached photo",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )
            val noImageRequest =
                preparer(searchEnabled = true, imageTarget = null, visionConfig = null)(
                    prompt = "Hello",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            assertAll(
                {
                    assertTrue(
                        toolPathRequest.options.activeTools
                            .map { it.name }
                            .contains("attached_image_inspect"),
                    )
                },
                {
                    assertFalse(
                        noImageRequest.options.activeTools
                            .map { it.name }
                            .contains("attached_image_inspect"),
                    )
                },
            )
        }

    @Test
    fun `TSD-14 artifact intent adds trio to activeTools without search_tools call`() =
        runTest {
            val request =
                preparer(searchEnabled = true, imageTarget = null)(
                    prompt = "Write a PDF report about quarterly revenue",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )
            val activeNames = request.options.activeTools.map { it.name }

            assertAll(
                { assertTrue(activeNames.contains("start_artifact")) },
                { assertTrue(activeNames.contains("append_blocks")) },
                { assertTrue(activeNames.contains("search_current_artifact")) },
                {
                    assertEquals(
                        ToolDisclosureMode.INTENT_ACTIVATED,
                        request.options.toolCatalog
                            .single { it.name == "start_artifact" }
                            .disclosureMode,
                    )
                },
            )
        }

    @Test
    fun `MUT-03 disclose_tool_schemas absent from preload and catalog`() =
        runTest {
            val request =
                preparer(searchEnabled = true, imageTarget = null)(
                    prompt = "Hello",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            assertAll(
                {
                    assertFalse(
                        request.options.toolCatalog
                            .map { it.name }
                            .contains("disclose_tool_schemas"),
                    )
                },
                {
                    assertFalse(
                        request.options.activeTools
                            .map { it.name }
                            .contains("disclose_tool_schemas"),
                    )
                },
                {
                    assertFalse(
                        ToolDefinition.ALL_TOOLS.map { it.name }.contains("disclose_tool_schemas"),
                    )
                },
            )
        }

    @Test
    fun `TSD-29 preparer rehydrates search_tools activations from monotonic store on next turn`() =
        runTest {
            val monotonicStore = FakeMonotonicToolActivationPort()
            monotonicStore.recordActivation(ChatId("chat-search-rehydrate"), setOf("append_blocks"))
            val preparer =
                preparer(
                    searchEnabled = true,
                    imageTarget = null,
                    monotonicToolActivation = monotonicStore,
                )

            val request =
                preparer(
                    prompt = "continue writing",
                    chatId = ChatId("chat-search-rehydrate"),
                    userMessageId = MessageId("user-2"),
                    assistantMessageId = MessageId("assistant-2"),
                    modelType = ModelType.DEFAULT,
                )

            assertTrue(
                request.options.activeTools.any { it.name == "append_blocks" },
                "Preparer should merge monotonic search_tools activations into activeTools",
            )
        }

    @Test
    fun `CAC-01 unconfigured cac keeps coding family out of catalog and active tools`() =
        runTest {
            val preparer = preparer(searchEnabled = true, imageTarget = null)

            val request =
                preparer(
                    prompt = "Hello",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            val catalogNames = request.options.toolCatalog.map { it.name }
            val activeNames = request.options.activeTools.map { it.name }
            assertAll(
                { assertTrue(codingToolNames.all { it !in catalogNames }, "catalog should exclude coding family: $catalogNames") },
                { assertTrue(codingToolNames.all { it !in activeNames }, "active tools should exclude coding family: $activeNames") },
            )
        }

    @Test
    fun `CAC-02 configured cac puts coding family in catalog on demand but not preloaded`() =
        runTest {
            val preparer =
                preparer(searchEnabled = true, imageTarget = null, cacConfigured = true, isLocalModel = false)

            val request =
                preparer(
                    prompt = "Hello",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            val catalogNames = request.options.toolCatalog.map { it.name }
            val activeNames = request.options.activeTools.map { it.name }
            assertAll(
                { assertTrue(codingToolNames.all { it in catalogNames }, "catalog should contain coding family: $catalogNames") },
                { assertTrue(codingToolNames.all { it !in activeNames }, "coding family must not preload: $activeNames") },
                {
                    assertEquals(
                        ToolDisclosureMode.DISCLOSE_ON_DEMAND,
                        request.options.toolCatalog
                            .single { it.name == "run_command" }
                            .disclosureMode,
                    )
                },
            )
        }

    @Test
    fun `ENC-1092 entitled with null endpoint falls back to artifact tools`() =
        runTest {
            val preparer =
                preparer(
                    searchEnabled = true,
                    imageTarget = null,
                    cacConfigured = true,
                    isLocalModel = false,
                    noEndpoint = true,
                )

            val request =
                preparer(
                    prompt = "Hello",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            val catalogNames = request.options.toolCatalog.map { it.name }
            assertTrue("start_artifact" in catalogNames, "fallback catalog carries start_artifact: $catalogNames")
            assertTrue(codingToolNames.none { it in catalogNames }, "unreachable CAC excludes coding family: $catalogNames")
        }

    @Test
    fun `ENC-1092 entitled with unreachable endpoint falls back to artifact tools`() =
        runTest {
            val preparer =
                preparer(
                    searchEnabled = true,
                    imageTarget = null,
                    cacConfigured = true,
                    isLocalModel = false,
                    endpointUnreachable = true,
                )

            val request =
                preparer(
                    prompt = "Hello",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            val catalogNames = request.options.toolCatalog.map { it.name }
            assertTrue("start_artifact" in catalogNames, "fallback catalog carries start_artifact: $catalogNames")
            assertTrue(codingToolNames.none { it in catalogNames }, "unreachable CAC excludes coding family: $catalogNames")
        }

    // ENC-396 cap evaluation (Sean decision): the family gets no exemption
    // from the 15-tool session cap. Whatever does not fit drops in order and
    // stays re-discoverable from the catalog, exactly like every other tool.
    @Test
    fun `CAC-03 coding family activates within the session cap alongside preloads`() =
        runTest {
            val preparer =
                preparer(searchEnabled = true, imageTarget = null, cacConfigured = true, isLocalModel = false)

            val request =
                preparer(
                    prompt = "Hello",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            val preloadNames = request.options.activeTools.map { it.name }
            val catalogNames = request.options.toolCatalog.map { it.name }
            assertTrue(preloadNames.none { it in codingToolNames }, "preload must stay coding-free: " + preloadNames)

            val monotonic = FakeMonotonicToolActivationPort()
            val registry = ToolSessionActivationRegistry(monotonicToolActivation = monotonic)
            registry.seedTurn(preloadNames)
            // Discovery activates start first; the gate then companion-activates
            // the remaining family in catalog order (RustLoop Handled path).
            registry.applySearchActivations(listOf("start_coding_session"), ChatId("chat"))
            registry.applySearchActivations(codingToolNames.drop(1), ChatId("chat"))

            val activatedNames = registry.orderedActiveNames()
            val expectedAccepted = codingToolNames.take(ToolSearchThresholds.MAX_ACTIVATED_TOOLS_PER_SESSION - preloadNames.size)
            assertAll(
                {
                    assertEquals(
                        preloadNames + expectedAccepted,
                        activatedNames,
                        "preloads first, then family in order until the cap",
                    )
                },
                {
                    assertEquals(
                        minOf(ToolSearchThresholds.MAX_ACTIVATED_TOOLS_PER_SESSION, preloadNames.size + codingToolNames.size),
                        activatedNames.size,
                    )
                },
                {
                    val dropped = codingToolNames.filter { it !in activatedNames }
                    assertTrue(
                        dropped.all { it in catalogNames },
                        "dropped family tools must remain catalog-discoverable: " + dropped,
                    )
                },
                {
                    assertEquals(
                        expectedAccepted.toSet(),
                        monotonic.activatedNames(ChatId("chat")),
                        "accepted activations persist monotonically",
                    )
                },
            )
        }

    private val codingToolNames =
        listOf(
            "start_coding_session",
            "run_command",
            "read_file",
            "write_file",
            "edit_file",
            "list_processes",
            "list_coding_environments",
            "read_process_log",
            "kill_process",
            "coding_session_status",
            "set_coding_todos",
            "stop_coding_session",
        )

    private fun preparer(
        searchEnabled: Boolean,
        imageTarget: ResolvedImageTarget?,
        cacConfigured: Boolean = false,
        isLocalModel: Boolean = true,
        endpointUrl: String? = null,
        noEndpoint: Boolean = false,
        endpointUnreachable: Boolean = false,
        visionConfig: ActiveModelConfiguration? = null,
        monotonicToolActivation: FakeMonotonicToolActivationPort = FakeMonotonicToolActivationPort(),
    ): ChatInferenceRequestPreparer {
        val fastConfig =
            ActiveModelConfiguration(
                modelId = "test-model",
                id = LocalModelConfigurationId("fast-text"),
                isLocal = isLocalModel,
                name = "Fast",
                systemPrompt = "Be concise.",
                reasoningEffort = null,
                temperature = 0.7,
                topK = null,
                topP = null,
                minP = null,
                maxTokens = 1024,
                repetitionPenalty = null,
                contextWindow = 4096,
                thinkingEnabled = false,
            )
        val toolArgumentsCodecPort = FakeToolArgumentsCodecPort()
        val memoriesRepository = FakeMemoriesPort()
        val activeModelProvider =
            FakeActiveModelProvider(configuration = fastConfig).apply {
                configurationsByType[ModelType.VISION] = visionConfig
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
            ).apply {
                resolvedImageTarget = imageTarget
            }
        val defaultModelRepository = FakeDefaultModelPort()
        val turnContextDependencies =
            TurnContextDependencies(
                memoriesRepository = memoriesRepository,
                toolArgumentsCodecPort = toolArgumentsCodecPort,
                toolExecutor = DummyToolExecutor,
                searchIntentClassifier = DummySearchIntentClassifier,
                activeModelProvider = activeModelProvider,
                messageRepository = messageRepository,
                defaultModelRepository = defaultModelRepository,
                mediaProviderRepository = FakeMediaProviderPort(),
                mediaToolDefinitionFactoryPort = FakeMediaToolDefinitionFactoryPort(),
                getProviderCapabilitiesUseCase = GetProviderCapabilitiesUseCase(),
            )
        return ChatInferenceRequestPreparer(
            turnContextDependencies = turnContextDependencies,
            settingsRepository =
                FakeSettingsPort(
                    initial =
                        SettingsData(
                            searchEnabled = searchEnabled,
                            tavilyKeyPresent = searchEnabled,
                            cacConfig =
                                CacConfig(
                                    defaultEnvironment = "stratum",
                                    defaultProject = "enclave",
                                ),
                            cacPasswordPresent = cacConfigured,
                        ),
                ),
            cacEffectiveEndpointPort =
                FakeCacEffectiveEndpointPort(
                    endpointUrl =
                        if (noEndpoint) {
                            null
                        } else {
                            endpointUrl ?: if (cacConfigured) "https://daemon.example.com/mcp" else null
                        },
                    reachableOverride = if (endpointUnreachable) false else null,
                ),
            entitlementPort =
                FakeEntitlementPort(
                    if (cacConfigured) {
                        com.browntowndev.enclave.domain.model.entitlement.EntitlementState.Entitled()
                    } else {
                        com.browntowndev.enclave.domain.model.entitlement.EntitlementState.SignedOut
                    },
                ),
            embeddingEnginePort =
                FakeEmbeddingEngine().apply {
                    uniformEmbedding = ToolSearchTestFixtures.genericTestEmbedding()
                },
            promptComposer = FakePromptComposer(),
            monotonicToolActivation = monotonicToolActivation,
            turnContextContributors =
                TurnContextContributors.defaults(dependencies = turnContextDependencies),
            clock = SystemClock(),)
    }

    private fun apiVisionConfig(): ActiveModelConfiguration =
        ActiveModelConfiguration(
            modelId = "vision-api",
            id = ApiModelConfigurationId("vision-api"),
            isLocal = false,
            name = "Vision API",
            systemPrompt = "Inspect images.",
            reasoningEffort = null,
            temperature = 0.2,
            topK = 40,
            topP = 0.95,
            maxTokens = 1024,
            minP = 0.0,
            repetitionPenalty = 1.0,
            contextWindow = 8192,
            thinkingEnabled = false,
            isMultimodal = true,
        )
}
