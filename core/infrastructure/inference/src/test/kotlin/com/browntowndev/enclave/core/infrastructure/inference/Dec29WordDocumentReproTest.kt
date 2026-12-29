package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort
import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.application.port.inference.AgentLoopPort
import com.browntowndev.enclave.application.port.inference.Bm25OnlyEmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.CompactionSummarizerPort
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.NoopCommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationRequest
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.NoopDeviceEnvironmentRepository
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.chat.ChatInferenceRequestPreparer
import com.browntowndev.enclave.application.usecase.chat.RollingSummarizer
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.application.usecase.chat.TurnContextContributors
import com.browntowndev.enclave.application.usecase.chat.TurnContextDependencies
import com.browntowndev.enclave.application.usecase.inference.ResolveCompactionSummaryModelUseCase
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeCacEffectiveEndpointPort
import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeInferenceFactory
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeMediaToolDefinitionFactoryPort
import com.browntowndev.enclave.core.testing.FakeMemoriesPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeMonotonicToolActivationPort
import com.browntowndev.enclave.core.testing.FakeSearchIntentClassifier
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.core.testing.FakeToolSearchResolverPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionContext
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.util.JTokkitTokenCounter
import com.browntowndev.enclave.domain.util.SystemClock
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Provider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * End-to-end scripted Dec 29, 2026 Word-document repro (ENC-1318):
 * - A cloud CAC model (Nemotron / OpenAI-compatible path) asked to create a Word
 *   document receives all 12 coding tools (including `list_coding_environments`,
 *   `start_coding_session`, and `run_command`) with full schemas on turn 1.
 * - `tool_discovery_tool` is absent (zero discovery loops possible).
 * - Listing environments succeeds before starting the coding session.
 * - `tools[]` JSON is byte-identical across turns 1, 2, and 3.
 */
class Dec29WordDocumentReproTest {
    @Test
    fun `word document request lists environments and starts coding session with zero discovery loops`() =
        runTest {
            val chatId = ChatId("chat-dec29-repro")
            val cloudConfig =
                ActiveModelConfiguration(
                    id = ApiModelConfigurationId("nemotron-free"),
                    isLocal = false,
                    name = "Nemotron",
                    modelId = "nvidia/nemotron-test",
                    systemPrompt = "Be helpful.",
                    reasoningEffort = null,
                    temperature = 0.7,
                    topK = 40,
                    topP = 0.95,
                    maxTokens = 1024,
                    minP = 0.0,
                    repetitionPenalty = 1.0,
                    contextWindow = 128_000,
                    thinkingEnabled = false,
                    isMultimodal = false,
                )
            val settings =
                SettingsData(
                    searchEnabled = true,
                    tavilyKeyPresent = true,
                    cacConfig = CacConfig(),
                    cacPasswordPresent = true,
                )
            val entitlementPort = FakeEntitlementPort(EntitlementState.Entitled())
            val turnDeps =
                TurnContextDependencies(
                    memoriesRepository = FakeMemoriesPort(),
                    toolArgumentsCodecPort = FakeToolArgumentsCodecPort(),
                    toolExecutor =
                        object : ToolExecutorPort {
                            override suspend fun execute(request: ToolCallRequest): ToolExecutionResult =
                                ToolExecutionResult(request.toolName, """{"environments":[]}""")
                        },
                    searchIntentClassifier = FakeSearchIntentClassifier(),
                    activeModelProvider = FakeActiveModelProvider(configuration = cloudConfig),
                    messageRepository =
                        FakeMessagePort(
                            initial =
                                listOf(
                                    Message(id = MessageId("u1"), chatId = chatId, content = Content(text = "")),
                                ),
                        ),
                    defaultModelRepository = FakeDefaultModelPort(),
                    mediaProviderRepository = FakeMediaProviderPort(),
                    mediaToolDefinitionFactoryPort = FakeMediaToolDefinitionFactoryPort(),
                    getProviderCapabilitiesUseCase = GetProviderCapabilitiesUseCase(),
                )
            val preparer =
                ChatInferenceRequestPreparer(
                    turnContextDependencies = turnDeps,
                    monotonicToolActivation = FakeMonotonicToolActivationPort(),
                    settingsRepository = FakeSettingsPort(initial = settings),
                    entitlementPort = entitlementPort,
                    cacEffectiveEndpointPort = FakeCacEffectiveEndpointPort("https://daemon.example.com/mcp"),
                    embeddingEnginePort = FakeEmbeddingEngine(),
                    promptComposer = SearchToolPromptComposer(),
                    searchIntentClassifier = FakeSearchIntentClassifier(),
                    turnContextContributors = TurnContextContributors.defaults(turnDeps),
                    clock = SystemClock(),
                )

            val prepared =
                preparer(
                    prompt = "Create a Word document about Q4 results",
                    chatId = chatId,
                    userMessageId = MessageId("u1"),
                    assistantMessageId = MessageId("a1"),
                    modelType = ModelType.DEFAULT,
                )

            val activeNames = prepared.options.activeTools.map { it.name }
            assertTrue(activeNames.containsAll(ToolDefinition.CODING_TOOL_NAME_SET))
            assertTrue(ToolDefinition.LIST_CODING_ENVIRONMENTS.name in activeNames)
            assertTrue(ToolDefinition.START_CODING_SESSION.name in activeNames)
            assertTrue(ToolDefinition.RUN_COMMAND.name in activeNames)
            assertFalse(ToolDefinition.SEARCH_TOOLS.name in activeNames)

            val capturedToolsJson = mutableListOf<String>()
            val toolSequence = mutableListOf<String>()
            val lifecycle = FakeCacSessionLifecyclePort()
            val listEnvResult = mutableListOf<AgentToolResult>()
            val startResult = mutableListOf<AgentToolResult>()

            val inner =
                object : RustCompatibleInferenceService {
                    override fun sendPrompt(prompt: String, closeConversation: Boolean): Flow<InferenceEvent> =
                        flowOf(InferenceEvent.Finished(ModelType.DEFAULT))

                    override fun sendPrompt(
                        prompt: String,
                        options: GenerationOptions,
                        closeConversation: Boolean,
                    ): Flow<InferenceEvent> = flowOf(InferenceEvent.Finished(ModelType.DEFAULT))

                    override suspend fun setHistory(messages: List<ChatMessage>) = Unit

                    override suspend fun closeSession() = Unit

                    override suspend fun completeSingleTurn(
                        sessionMessages: List<AgentLoopMessage>,
                        systemPrompt: String,
                        contextSidecars: String?,
                        availableTools: List<ToolDefinition>,
                        allowToolCall: Boolean,
                        onTextToken: suspend (String) -> Unit,
                        onThinkingToken: suspend (String) -> Unit,
                        options: GenerationOptions,
                        onLifecycleEvent: suspend (InferenceEvent) -> Unit,
                    ): AgentModelTurnResult {
                        val body =
                            ProvidedRequestMapper.buildRequestBody(
                                catalogModelId = "nvidia/nemotron-test",
                                promptInputs = ProvidedPromptInputs(sessionMessages, systemPrompt, contextSidecars),
                                availableTools = availableTools,
                                allowToolCall = allowToolCall,
                                options = options,
                            )
                        capturedToolsJson.add(body["tools"].toString())
                        return AgentModelTurnResult(
                            assistantText = "done",
                            toolCalls = emptyList(),
                            finishReason = AgentFinishReason.Stop,
                        )
                    }
                }

            val port =
                object : AgentLoopPort {
                    override fun execute(
                        initialMessages: List<ChatMessage>,
                        config: AgentLoopConfig,
                        sessionContext: AgentLoopSessionContext,
                        host: AgentLoopHostCallbacks,
                    ): Flow<AgentLoopEvent> =
                        channelFlow {
                            // Turn 1: model inspects tools[] and calls list_coding_environments.
                            host.completeModelTurn(emptyList(), "sys", activeNames, true)
                            toolSequence.add(ToolDefinition.LIST_CODING_ENVIRONMENTS.name)
                            listEnvResult.addAll(
                                host.executeTools(
                                    listOf(
                                        AgentToolCall(
                                            callId = "c1",
                                            name = ToolDefinition.LIST_CODING_ENVIRONMENTS.name,
                                            argumentsJson = "{}",
                                        ),
                                    ),
                                ),
                            )
                            // Turn 2: model starts the coding session.
                            host.completeModelTurn(emptyList(), "sys", activeNames, true)
                            toolSequence.add(ToolDefinition.START_CODING_SESSION.name)
                            startResult.addAll(
                                host.executeTools(
                                    listOf(
                                        AgentToolCall(
                                            callId = "c2",
                                            name = ToolDefinition.START_CODING_SESSION.name,
                                            argumentsJson = "{}",
                                        ),
                                    ),
                                ),
                            )
                            // Turn 3: follow-up model turn with identical tools[] prefix.
                            host.completeModelTurn(emptyList(), "sys", activeNames, true)
                            send(AgentLoopEvent.Finished)
                        }
                }

            val service =
                RustLoopInferenceService(
                    inner = inner,
                    agentLoopPort = port,
                    toolExecutor =
                        object : ToolExecutorPort {
                            override suspend fun execute(request: ToolCallRequest): ToolExecutionResult =
                                ToolExecutionResult(
                                    request.toolName,
                                    """{"environments":[{"name":"docs","published":true}]}""",
                                )
                        },
                    provider = "OPENAI",
                    modelType = ModelType.DEFAULT,
                    inferenceFactoryProvider = Provider { FakeInferenceFactory() },
                    rollingSummarizer = RollingSummarizer(JTokkitTokenCounter),
                    resolveCompactionSummaryModel =
                        ResolveCompactionSummaryModelUseCase(FakeActiveModelProvider(), JTokkitTokenCounter),
                    committedInferenceTranscripts = InMemoryCommittedInferenceTranscriptStore(),
                    deviceEnvironmentRepository = NoopDeviceEnvironmentRepository,
                    searchToolsHostCoordinator =
                        SearchToolsHostCoordinator(
                            embeddingEngine = Bm25OnlyEmbeddingEnginePort,
                            toolSearchResolver = FakeToolSearchResolverPort(),
                        ),
                    monotonicToolActivation = InMemoryMonotonicToolActivationStore(),
                    compactionSummarizer = CompactionSummarizerPort.Dummy,
                    deviceMemoryProbe = DeviceMemoryProbePort.Permissive,
                    committedInferencePrompts = NoopCommittedInferencePromptPort,
                    outboundToolConfirmationPort =
                        object : OutboundToolConfirmationPort {
                            override val pendingRequest = MutableStateFlow<OutboundToolConfirmationRequest?>(null)

                            override suspend fun requestConfirmation(chatId: ChatId?, toolName: String): Boolean = true

                            override fun resolve(requestId: String, approved: Boolean) = Unit
                        },
                    cacCodingGateWiring =
                        CacCodingGateWiring(
                            lifecycle = lifecycle,
                            entitlementPort = entitlementPort,
                        ),
                    telemetry = FakeTelemetry(),
                )

            service.sendPrompt("Create a Word document about Q4 results", prepared.options).toList()

            assertEquals(
                listOf(
                    ToolDefinition.LIST_CODING_ENVIRONMENTS.name,
                    ToolDefinition.START_CODING_SESSION.name,
                ),
                toolSequence,
            )
            assertFalse(listEnvResult.single().softFailure)
            assertFalse(startResult.single().softFailure)
            assertTrue(lifecycle.calls.any { it.startsWith("createAndBind") })
            assertTrue(prepared.options.toolCatalog.none { it.name == ToolDefinition.SEARCH_TOOLS.name })
            assertEquals(3, capturedToolsJson.size)
            assertEquals(capturedToolsJson[0], capturedToolsJson[1])
            assertEquals(capturedToolsJson[1], capturedToolsJson[2])

            val firstTurnToolNames =
                Json
                    .parseToJsonElement(capturedToolsJson[0])
                    .jsonArray
                    .map { it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content }
            assertTrue(firstTurnToolNames.containsAll(ToolDefinition.CODING_TOOL_NAME_SET))
            assertFalse(ToolDefinition.SEARCH_TOOLS.name in firstTurnToolNames)
        }
}
