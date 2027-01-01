package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.util.SystemClock

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.telemetry.Telemetry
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
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.ResolvedImageTarget
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.error.EmbeddingModelNotReadyException
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode
import com.browntowndev.enclave.domain.model.inference.ToolSearchThresholds
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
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
    fun `TSD-01 preparer preloads static built-in bundles and excludes disclose_tool_schemas`() =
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

            val activeNames = request.options.activeTools.map { it.name }
            assertAll(
                {
                    assertTrue(
                        activeNames.containsAll(
                            listOf("read_context_reference", "web_search", "web_extract") +
                                ToolDefinition.MEMORY_TOOL_NAME_SET +
                                ToolDefinition.LIBRARY_TOOL_NAME_SET,
                        ),
                        "expected static built-in bundles active from turn 1: $activeNames",
                    )
                },
                { assertFalse("tool_discovery_tool" in activeNames, "no discovery tool without deferred extensions") },
                {
                    assertFalse(
                        request.options.toolCatalog
                            .map { it.name }
                            .contains("disclose_tool_schemas"),
                    )
                },
                { assertEquals(null, request.options.toolSearchIndex) },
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
                        ToolDisclosureMode.PRELOADED,
                        request.options.toolCatalog
                            .single { it.name == "search_library" }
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
                    val activeNames = request.options.activeTools.map { it.name }
                    assertFalse("web_search" in activeNames)
                    assertFalse("web_extract" in activeNames)
                    assertFalse("tool_discovery_tool" in activeNames)
                    assertTrue("read_context_reference" in activeNames)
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
    fun `ENC-1429 document intent adds no artifact tools to activeTools`() =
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
                { assertFalse(activeNames.contains("start_artifact")) },
                { assertFalse(activeNames.contains("append_blocks")) },
                { assertFalse(activeNames.contains("search_current_artifact")) },
                { assertFalse(request.options.toolCatalog.map { it.name }.contains("start_artifact")) },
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
            monotonicStore.recordActivation(ChatId("chat-search-rehydrate"), setOf("run_command"))
            val preparer =
                preparer(
                    searchEnabled = true,
                    imageTarget = null,
                    cacConfigured = true,
                    isLocalModel = false,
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
                request.options.activeTools.any { it.name == "run_command" },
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
    fun `CAC-02 configured cac preloads full coding family atomically from turn 1`() =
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
                { assertTrue(codingToolNames.all { it in activeNames }, "coding family must preload atomically: $activeNames") },
                {
                    assertEquals(
                        ToolDisclosureMode.PRELOADED,
                        request.options.toolCatalog
                            .single { it.name == "run_command" }
                            .disclosureMode,
                    )
                },
                {
                    assertEquals(
                        ToolDisclosureMode.PRELOADED,
                        request.options.toolCatalog
                            .single { it.name == "list_coding_environments" }
                            .disclosureMode,
                    )
                },
            )
        }

    @Test
    fun `ENC-1429 entitled Live turn shows coding tools with no endpoint probe`() =
        runTest {
            val preparer =
                preparer(
                    searchEnabled = true,
                    imageTarget = null,
                    cacConfigured = true,
                    isLocalModel = false,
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
            assertTrue(codingToolNames.all { it in catalogNames }, "Live catalog carries coding family: $catalogNames")
            assertTrue("start_artifact" !in catalogNames, "Live catalog excludes removed artifact tools: $catalogNames")
        }

    // ENC-1429: no probe decides document tool visibility; a Live turn
    // always carries the coding family and tool execution surfaces any
    // real CAC error.
    @Test
    fun `ENC-1429 entitled Live turn fails open to coding tools`() =
        runTest {
            val preparer =
                preparer(
                    searchEnabled = true,
                    imageTarget = null,
                    cacConfigured = true,
                    isLocalModel = false,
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
            assertTrue(codingToolNames.all { it in catalogNames }, "fail-open catalog carries coding family: $catalogNames")
            assertTrue("start_artifact" !in catalogNames, "fail-open catalog excludes artifact family: $catalogNames")
        }

    @Test
    fun `CAC-03 full coding family stays active alongside static preloads without cap truncation`() =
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

            val activeNames = request.options.activeTools.map { it.name }
            assertTrue(
                activeNames.size > ToolSearchThresholds.MAX_ACTIVATED_TOOLS_PER_SESSION,
                "static built-in prefix with 12 coding tools exceeds legacy 15-tool cap: $activeNames",
            )
            assertTrue(
                codingToolNames.all { it in activeNames },
                "all 12 coding tools must be active with zero cap truncation: $activeNames",
            )

            val monotonic = FakeMonotonicToolActivationPort()
            val registry = ToolSessionActivationRegistry(monotonicToolActivation = monotonic)
            registry.seedTurn(activeNames)
            // Dynamic extension discovery still gets its own budget on top of the static prefix.
            registry.applySearchActivations(listOf("mcp_ext_tool"), ChatId("chat"))
            assertTrue("mcp_ext_tool" in registry.orderedActiveNames())
        }

    @Test
    fun `ENC-1318 LiteRT tier exposes only eligible LiteRtNativeToolNames CALLABLE upfront`() =
        runTest {
            val eligible =
                eligibleTools(
                    skillFlags =
                        ToolSkillFlags(
                            webSearchConfigured = true,
                            xSearchConfigured = true,
                            hasDeferredExtensions = false,
                        ),
                    cacAccess = com.browntowndev.enclave.domain.model.cac.CacAccess.Live,
                    imageHandling = ChatImageHandling.TOOL,
                    mediaTools = MediaToolSelection(null, null, null),
                )
            val activeNames =
                resolvePreloadedActiveToolNames(
                    eligibleTools = eligible,
                    strategy = com.browntowndev.enclave.domain.model.inference.ToolCallStrategy.LITE_RT_NATIVE,
                )
            val expected =
                com.browntowndev.enclave.domain.model.inference.LiteRtNativeToolNames.CALLABLE -
                    ToolDefinition.SEARCH_TOOLS.name
            assertEquals(expected, activeNames)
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
        visionConfig: ActiveModelConfiguration? = null,
        monotonicToolActivation: FakeMonotonicToolActivationPort = FakeMonotonicToolActivationPort(),
        embeddingFailure: Throwable? = null,
        telemetry: Telemetry = FakeTelemetry(),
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
                    failure = embeddingFailure
                    if (embeddingFailure == null) {
                        uniformEmbedding = ToolSearchTestFixtures.genericTestEmbedding()
                    }
                },
            promptComposer = FakePromptComposer(),
            monotonicToolActivation = monotonicToolActivation,
            turnContextContributors =
                TurnContextContributors.defaults(dependencies = turnContextDependencies),
            clock = SystemClock(),
            telemetry = telemetry,
        )
    }

    @Test
    fun `preparer degrades when embedding model is not ready instead of failing the turn (ENC-1474)`() =
        runTest {
            val telemetry = FakeTelemetry()
            val preparer =
                preparer(
                    searchEnabled = true,
                    imageTarget = null,
                    embeddingFailure =
                        EmbeddingModelNotReadyException("Utility ONNX unsupported on this ABI [x86_64]"),
                    telemetry = telemetry,
                )

            val request =
                preparer(
                    prompt = "Hello",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            assertTrue(request.options.activeTools.isNotEmpty())
            assertTrue(request.options.toolSearchIndex?.embeddingsByToolName.isNullOrEmpty())

            // ENC-1474: this harness has no deferred catalog, so only the
            // embedding-resolve degrade records; the catalog-build site is
            // covered by ToolSearchCatalogBuilderTest.
            val degraded =
                telemetry.emittedOperationOutcomes.filter {
                    it.errorType == OperationErrorType.MODEL_NOT_READY
                }
            assertEquals(1, degraded.size)
            assertEquals(
                setOf(OperationName(EMBEDDING_RESOLVE_OPERATION)),
                degraded.map { it.operationName }.toSet(),
            )
            degraded.forEach { outcome ->
                assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
                assertEquals(false, outcome.isTerminal)
                assertEquals(null, outcome.exceptionClass)
                assertEquals(null, outcome.exceptionMessage)
            }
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
