package com.browntowndev.enclave.core.infrastructure.inference
import com.browntowndev.enclave.application.usecase.chat.ChatInferenceRequestPreparer
import com.browntowndev.enclave.application.usecase.chat.PreparedChatInferenceRequest
import com.browntowndev.enclave.application.usecase.chat.DummyToolExecutor
import com.browntowndev.enclave.application.usecase.chat.TurnContextContributors
import com.browntowndev.enclave.application.usecase.chat.TurnContextDependencies

import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.domain.util.ToolDiscoveryInstruction

import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.core.testing.fakeActiveModelProvider
import com.browntowndev.enclave.core.testing.fakeMessageRepository
import com.browntowndev.enclave.core.testing.fakeSettingsRepository
import com.browntowndev.enclave.core.testing.FakeCacEffectiveEndpointPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeMediaToolDefinitionFactoryPort
import com.browntowndev.enclave.core.testing.FakeMemoriesPort
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.SearchIntentClassifierPort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.infrastructure.inference.SearchToolPromptComposer
import com.browntowndev.enclave.core.testing.FakeMonotonicToolActivationPort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import com.browntowndev.enclave.core.testing.FakeEntitlementPort

class ChatInferenceRequestPreparerCacheStabilityTest {
    // ---------------------------------------------------------------------------
    // Shared helpers
    // ---------------------------------------------------------------------------

    private fun apiModelConfig(): ActiveModelConfiguration =
        ActiveModelConfiguration(
            id = ApiModelConfigurationId("api-model"),
            isLocal = false,
            name = "API Model",
            modelId = "test-model",
            systemPrompt = "Be concise.",
            reasoningEffort = null,
            temperature = 0.7,
            topK = 40,
            topP = 0.95,
            maxTokens = 512,
            minP = 0.0,
            repetitionPenalty = 1.0,
            contextWindow = 8192,
            thinkingEnabled = false,
            isMultimodal = false,
        )

    private fun localModelConfig(): ActiveModelConfiguration =
        ActiveModelConfiguration(
            id = LocalModelConfigurationId("local-model"),
            isLocal = true,
            name = "Local Model",
            modelId = "local-test-model",
            systemPrompt = "Be concise.",
            reasoningEffort = null,
            temperature = 0.7,
            topK = 40,
            topP = 0.95,
            maxTokens = 512,
            minP = 0.0,
            repetitionPenalty = 1.0,
            contextWindow = 8192,
            thinkingEnabled = false,
            isMultimodal = false,
            localModelFormat = ModelFileFormat.GGUF,
        )

    private fun fakeMemoriesRepository(): FakeMemoriesPort = FakeMemoriesPort()

    private fun fakeEmbeddingEngine(): FakeEmbeddingEngine = FakeEmbeddingEngine()

    private fun neverSearchClassifier(): SearchIntentClassifierPort =
        object : SearchIntentClassifierPort {
            override fun requiresSearch(
                embedding: FloatArray,
                threshold: Float,
            ): Boolean = false

            override fun getSearchIntentProbability(embedding: FloatArray): Float = 0.0f
        }

    private fun buildPreparer(
        settings: SettingsData,
        monotonicToolActivation: MonotonicToolActivationPort,
        searchIntentClassifier: SearchIntentClassifierPort = neverSearchClassifier(),
        activeModelProvider: ActiveModelProviderPort = fakeActiveModelProvider(fastConfig = apiModelConfig()),
        defaultModelRepository: FakeDefaultModelPort = FakeDefaultModelPort(),
    ): ChatInferenceRequestPreparer {
        val toolArgumentsCodecPort = FakeToolArgumentsCodecPort()
        val memoriesRepository = fakeMemoriesRepository()
        val messageRepository =
            fakeMessageRepository(
                initialMessages =
                    listOf(
                        Message(
                            id = MessageId("user"),
                            chatId = ChatId("chat-1"),
                            content = Content(text = ""),
                        ),
                    ),
            )
        val turnContextDependencies =
            TurnContextDependencies(
                memoriesRepository = memoriesRepository,
                toolArgumentsCodecPort = toolArgumentsCodecPort,
                toolExecutor = DummyToolExecutor,
                searchIntentClassifier = searchIntentClassifier,
                activeModelProvider = activeModelProvider,
                messageRepository = messageRepository,
                defaultModelRepository = defaultModelRepository,
                mediaProviderRepository = FakeMediaProviderPort(),
                mediaToolDefinitionFactoryPort = FakeMediaToolDefinitionFactoryPort(),
                getProviderCapabilitiesUseCase = GetProviderCapabilitiesUseCase(),
            )
        return ChatInferenceRequestPreparer(
            turnContextDependencies = turnContextDependencies,
            settingsRepository = fakeSettingsRepository(settings),
            cacEffectiveEndpointPort =
                FakeCacEffectiveEndpointPort(
                    endpointUrl = if (settings.cacPasswordPresent) "https://daemon.example.com/mcp" else null,
                ),
            entitlementPort =
                FakeEntitlementPort(
                    if (settings.cacPasswordPresent) {
                        com.browntowndev.enclave.domain.model.entitlement.EntitlementState.Entitled()
                    } else {
                        com.browntowndev.enclave.domain.model.entitlement.EntitlementState.Checking
                    },
                ),
            embeddingEnginePort = fakeEmbeddingEngine(),
            promptComposer = SearchToolPromptComposer(),
            searchIntentClassifier = searchIntentClassifier,
            monotonicToolActivation = monotonicToolActivation,
            turnContextContributors =
                TurnContextContributors.defaults(dependencies = turnContextDependencies),
            clock = SystemClock(),)
    }

    private suspend fun invoke(
        preparer: ChatInferenceRequestPreparer,
        prompt: String,
        chatId: String = "chat-1",
    ) = preparer(
        prompt = prompt,
        chatId = ChatId(chatId),
        userMessageId = MessageId("user"),
        assistantMessageId = MessageId("assistant"),
        modelType = ModelType.DEFAULT,
    )

    // ---------------------------------------------------------------------------
    // ENC-1156 — Provided assignment configures search tools without BYOK keys
    // ---------------------------------------------------------------------------

    @Test
    fun ENC1156_provided_assignment_without_byok_keys_advertises_search_tools() =
        runTest {
            val settings =
                SettingsData(
                    searchEnabled = true,
                    tavilyKeyPresent = false,
                    xSearchEnabled = true,
                    xApiKeyPresent = false,
                )
            val providedDefaults =
                FakeDefaultModelPort().apply {
                    seed(
                        DefaultModelAssignment.fromTarget(
                            ModelType.DEFAULT,
                            DefaultModelTarget.Provided("catalog/model-1"),
                        ),
                    )
                }
            val providedPreparer =
                buildPreparer(
                    settings = settings,
                    monotonicToolActivation = FakeMonotonicToolActivationPort(),
                    defaultModelRepository = providedDefaults,
                )
            val providedResult = invoke(providedPreparer, "hello")
            val providedCatalogNames = providedResult.options.toolCatalog.map { it.name }
            assertTrue(providedCatalogNames.contains("web_search"), "ENC-1156: web_search advertised")
            assertTrue(providedCatalogNames.contains("web_extract"), "ENC-1156: web_extract advertised")
            assertTrue(
                providedCatalogNames.contains("search_x_recent"),
                "ENC-1156: search_x_recent advertised",
            )

            val legacyPreparer =
                buildPreparer(
                    settings = settings,
                    monotonicToolActivation = FakeMonotonicToolActivationPort(),
                )
            val legacyResult = invoke(legacyPreparer, "hello")
            val legacyCatalogNames = legacyResult.options.toolCatalog.map { it.name }
            assertFalse(
                legacyCatalogNames.contains("web_search"),
                "ENC-1156: no web_search without BYOK key or Provided assignment",
            )
        }

    // ---------------------------------------------------------------------------
    // CSPC-04a — deferred tool never activated; system prompt catalog block identical
    // ---------------------------------------------------------------------------

    @Test
    fun CSPC_04a_deferred_tool_no_activation_catalog_bytes_identical_across_turns() =
        runTest {
            val store = FakeMonotonicToolActivationPort()
            val preparer =
                buildPreparer(
                    settings = SettingsData(searchEnabled = true, tavilyKeyPresent = true),
                    monotonicToolActivation = store,
                    activeModelProvider = fakeActiveModelProvider(fastConfig = localModelConfig()),
                )

            val result1 = invoke(preparer, "hello")
            val systemPrompt1 = result1.options.systemPrompt

            val result2 = invoke(preparer, "hello again")
            val systemPrompt2 = result2.options.systemPrompt

            assertTrue(
                systemPrompt1?.contains("# TOOL DISCOVERY:") == true,
                "Turn 1 system prompt should contain discovery instructions",
            )
            assertTrue(
                systemPrompt2?.contains("# TOOL DISCOVERY:") == true,
                "Turn 2 system prompt should contain discovery instructions",
            )
            assertEquals(
                systemPrompt1,
                systemPrompt2,
                "CSPC-04a: systemPrompt1 must equal systemPrompt2 across turns with no intent activation",
            )
        }

    // ---------------------------------------------------------------------------
    // CSPC-04b — artifact intent activates start_artifact on turn 2 but not 1; monotonic store
    //             keeps the catalog identical on turn 3. (search_x_recent is now preloaded, so it
    //             can no longer demonstrate a deferred->activated flip; start_artifact is the
    //             intent-gated vehicle. A preloaded tool stays PRELOADED on every turn.)
    // ---------------------------------------------------------------------------

    @Test
    fun CSPC_04b_deferred_tool_flips_to_intent_activated_turn2_catalog_stable_monotonic_union() =
        runTest {
            val store = FakeMonotonicToolActivationPort()
            val preparer =
                buildPreparer(
                    settings =
                        SettingsData(
                            searchEnabled = true,
                            tavilyKeyPresent = true,
                            xSearchEnabled = true,
                            xApiKeyPresent = true,
                        ),
                    monotonicToolActivation = store,
                    activeModelProvider = fakeActiveModelProvider(fastConfig = localModelConfig()),
                )

            val result1 = invoke(preparer, "plain text")

            assertEquals(
                ToolDisclosureMode.DISCLOSE_ON_DEMAND,
                disclosureModeOf(result1, "start_artifact"),
                "CSPC-04b turn 1: start_artifact should be DISCLOSE_ON_DEMAND",
            )
            assertEquals(
                ToolDisclosureMode.PRELOADED,
                disclosureModeOf(result1, "search_x_recent"),
                "CSPC-04b turn 1: search_x_recent should be PRELOADED (cache-stable from turn 1)",
            )

            val result2 = invoke(preparer, "export this conversation as a markdown artifact")
            val systemPromptTurn2 = result2.options.systemPrompt

            assertEquals(
                ToolDisclosureMode.INTENT_ACTIVATED,
                disclosureModeOf(result2, "start_artifact"),
                "CSPC-04b turn 2: start_artifact should be INTENT_ACTIVATED after artifact intent fires",
            )

            val result3 = invoke(preparer, "plain text again")
            val systemPromptTurn3 = result3.options.systemPrompt

            assertEquals(
                ToolDisclosureMode.INTENT_ACTIVATED,
                disclosureModeOf(result3, "start_artifact"),
                "CSPC-04b turn 3: start_artifact must remain INTENT_ACTIVATED (monotonic union)",
            )
            assertEquals(
                ToolDisclosureMode.PRELOADED,
                disclosureModeOf(result3, "search_x_recent"),
                "CSPC-04b turn 3: search_x_recent stays PRELOADED across turns",
            )
            assertEquals(
                systemPromptTurn2,
                systemPromptTurn3,
                "CSPC-04b: systemPromptTurn2 must equal systemPromptTurn3 — catalog must not regress",
            )
        }

    // ---------------------------------------------------------------------------
    // CSPC-04c — runtime search_tools does NOT affect the preparer's catalog
    //             on the following turn
    // ---------------------------------------------------------------------------

    @Test
    fun CSPC_04c_runtime_search_tools_does_not_mutate_preparer_catalog_next_turn() =
        runTest {
            val store = FakeMonotonicToolActivationPort()
            val preparer =
                buildPreparer(
                    // webSearchConfigured=false so start_artifact is deferred
                    settings = SettingsData(searchEnabled = false),
                    monotonicToolActivation = store,
                    activeModelProvider = fakeActiveModelProvider(fastConfig = localModelConfig()),
                )

            val result1 = invoke(preparer, "what is the weather today", chatId = "chat-2")
            val systemPromptTurn1 = result1.options.systemPrompt

            assertTrue(
                systemPromptTurn1?.contains("# TOOL DISCOVERY:") == true,
                "CSPC-04c turn 1: system prompt should contain discovery instructions",
            )

            // Without a runtime search_tools call, monotonic state is unchanged between turns.
            // Turn 2 should see the same discovery prompt as turn 1.

            val result2 = invoke(preparer, "tell me more", chatId = "chat-2")
            val systemPromptTurn2 = result2.options.systemPrompt

            assertTrue(
                systemPromptTurn2?.contains("# TOOL DISCOVERY:") == true,
                "CSPC-04c turn 2: system prompt should still contain discovery instructions",
            )
            assertEquals(
                systemPromptTurn1,
                systemPromptTurn2,
                "CSPC-04c: systemPromptTurn1 must equal systemPromptTurn2 — no catalog drift without intent activation",
            )
        }

    // ---------------------------------------------------------------------------
    // CSPC-MUTDEF-01 — identity MonotonicToolActivationPort causes catalog to shrink on turn 3.
    //                  Uses start_artifact (intent-gated) as the vehicle; search_x_recent is now
    //                  preloaded and would stay PRELOADED regardless of the store, so it cannot
    //                  surface the regression.
    // ---------------------------------------------------------------------------

    @Test
    fun CSPC_MUTDEF_01_identity_monotonic_store_causes_catalog_regression_on_turn3() =
        runTest {
            val preparer =
                buildPreparer(
                    settings =
                        SettingsData(
                            searchEnabled = true,
                            tavilyKeyPresent = true,
                            xSearchEnabled = true,
                            xApiKeyPresent = true,
                        ),
                    monotonicToolActivation = IdentityMonotonicToolActivationPort,
                    activeModelProvider = fakeActiveModelProvider(fastConfig = localModelConfig()),
                )

            val result2 = invoke(preparer, "export this conversation as a markdown artifact")
            val toolCatalogTurn2 = result2.options.toolCatalog

            assertEquals(
                ToolDisclosureMode.INTENT_ACTIVATED,
                disclosureModeOf(result2, "start_artifact"),
                "CSPC-MUTDEF-01 turn 2: start_artifact should be INTENT_ACTIVATED",
            )

            val result3 = invoke(preparer, "plain text")
            val toolCatalogTurn3 = result3.options.toolCatalog

            assertEquals(
                ToolDisclosureMode.DISCLOSE_ON_DEMAND,
                disclosureModeOf(result3, "start_artifact"),
                "CSPC-MUTDEF-01 turn 3: identity stub returns DISCLOSE_ON_DEMAND (regressed — confirms stub is broken)",
            )
            assertNotEquals(
                toolCatalogTurn2,
                toolCatalogTurn3,
                "CSPC-MUTDEF-01: toolCatalogTurn2 must NOT equal toolCatalogTurn3 when using identity stub — proves stub is insufficient",
            )
        }

    // ---------------------------------------------------------------------------
    // ENC-974 — coding hint survives compaction and is cache-stable
    // ---------------------------------------------------------------------------

    private fun cacSettings(): SettingsData =
        SettingsData(
            searchEnabled = true,
            tavilyKeyPresent = true,
            cacConfig = CacConfig(),
            cacPasswordPresent = true,
        )

    /**
     * Compacted-chat fixture mirroring ChatHistoryRehydrator's output shape: the saved
     * summary is prepended as a SYSTEM message ahead of the surviving history. The
     * preparer receives that turn snapshot via historyMessages; its system prompt must
     * still carry the coding hint (summaries contain no tool routing).
     */
    private fun compactedHistory(): List<Message> =
        listOf(
            Message(
                id = MessageId("summary"),
                chatId = ChatId("chat-1"),
                role = Role.SYSTEM,
                content = Content(text = "Summary of previous conversation:\nUser was refactoring a Kotlin module."),
            ),
            Message(
                id = MessageId("user"),
                chatId = ChatId("chat-1"),
                role = Role.USER,
                content = Content(text = "continue the build"),
            ),
        )

    @Test
    fun ENC974_compacted_chat_local_has_no_coding_hint_under_document_routing() =
        runTest {
            val preparer =
                buildPreparer(
                    settings = cacSettings(),
                    monotonicToolActivation = FakeMonotonicToolActivationPort(),
                    activeModelProvider = fakeActiveModelProvider(fastConfig = localModelConfig()),
                )

            val result =
                preparer(
                    prompt = "continue the build",
                    chatId = ChatId("chat-1"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                    historyMessages = compactedHistory(),
                )

            // ENC-1092 supersedes the ENC-974 local expectation: a local
            // model never gets CAC tools, so no coding hint renders and the
            // docgen artifact tools are the document path instead.
            val systemPrompt = result.options.systemPrompt
            assertFalse(
                systemPrompt?.contains(SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT) == true,
                "ENC-1092: local model must not see the coding hint",
            )
            assertFalse(
                systemPrompt?.contains(ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY) == true,
                "ENC-1092: local model must not see the coding discovery query",
            )
            assertTrue(
                result.options.toolCatalog.any { it.name == "start_artifact" },
                "ENC-1092: local model catalog carries the fallback document path",
            )
            assertFalse(
                result.options.volatileTurnContext?.contains(SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT) == true,
                "ENC-974: hint must never appear in volatileTurnContext",
            )
        }

    @Test
    fun ENC974_compacted_chat_api_sdk_native_keeps_coding_hint_in_system_prompt_only() =
        runTest {
            val preparer =
                buildPreparer(
                    settings = cacSettings(),
                    monotonicToolActivation = FakeMonotonicToolActivationPort(),
                    activeModelProvider = fakeActiveModelProvider(fastConfig = apiModelConfig()),
                )

            val result =
                preparer(
                    prompt = "continue the build",
                    chatId = ChatId("chat-1"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                    historyMessages = compactedHistory(),
                )

            assertTrue(
                result.options.systemPrompt?.contains(SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT) == true,
                "ENC-974: compacted SDK-native chat system prompt must contain the coding hint",
            )
            assertFalse(
                result.options.volatileTurnContext?.contains(SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT) == true,
                "ENC-974: hint must never appear in volatileTurnContext",
            )
        }

    @Test
    fun ENC974_coding_hint_is_deterministic_across_turns() =
        runTest {
            // ENC-1092: the hint only renders on the CAC document path, which
            // a local model never takes; use the API config here.
            val preparer =
                buildPreparer(
                    settings = cacSettings(),
                    monotonicToolActivation = FakeMonotonicToolActivationPort(),
                    activeModelProvider = fakeActiveModelProvider(fastConfig = apiModelConfig()),
                )

            val turn1 = invoke(preparer, "hello")
            val turn2 = invoke(preparer, "hello again")

            assertTrue(
                turn1.options.systemPrompt?.contains(SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT) == true,
                "ENC-974: CAC-configured system prompt must contain the coding hint",
            )
            assertEquals(
                turn1.options.systemPrompt,
                turn2.options.systemPrompt,
                "ENC-974: system prompts must be byte-identical across turns (hint carries no chat id/timestamp)",
            )
        }

    @Test
    fun ENC974_no_cac_no_coding_hint() =
        runTest {
            val preparer =
                buildPreparer(
                    settings = SettingsData(searchEnabled = true, tavilyKeyPresent = true),
                    monotonicToolActivation = FakeMonotonicToolActivationPort(),
                    activeModelProvider = fakeActiveModelProvider(fastConfig = localModelConfig()),
                )

            val result = invoke(preparer, "hello")

            assertFalse(
                result.options.systemPrompt?.contains(SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT) == true,
                "ENC-974: without CAC the coding family is absent from the catalog, so no hint",
            )
        }

    // ---------------------------------------------------------------------------
    // Test helpers
    // ---------------------------------------------------------------------------

    private fun disclosureModeOf(
        result: PreparedChatInferenceRequest,
        toolName: String,
    ): ToolDisclosureMode =
        result.options.toolCatalog
            .single { it.name == toolName }
            .disclosureMode

    /**
     * Identity stub — always returns [newNames] unchanged (does NOT accumulate).
     * Used by CSPC-MUTDEF-01 to prove the real store is required.
     */
    private object IdentityMonotonicToolActivationPort : MonotonicToolActivationPort {
        private var lastNames = emptySet<String>()

        override fun activatedNames(chatId: ChatId): Set<String> = lastNames

        override fun recordActivation(
            chatId: ChatId,
            newNames: Set<String>,
        ) {
            lastNames = newNames
        }

        override fun clearSession(chatId: ChatId) {
            lastNames = emptySet()
        }
    }
}
