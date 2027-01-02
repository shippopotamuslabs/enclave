package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort
import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.application.port.inference.AgentLoopPort
import com.browntowndev.enclave.application.port.inference.Bm25OnlyEmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.CompactionSummarizerPort
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.NoopCommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.NoopDeviceEnvironmentRepository
import com.browntowndev.enclave.application.usecase.chat.RollingSummarizer
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.application.usecase.inference.ResolveCompactionSummaryModelUseCase
import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationSignature
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeInferenceFactory
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeToolSearchResolverPort
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionContext
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.LiteRtNativeToolNames
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.util.JTokkitTokenCounter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import javax.inject.Provider

/**
 * ENC-1318 Slice 3 invariants:
 * - Provider `tools[]` JSON is byte-identical within and across turns (no mid-turn growth).
 * - `GatewayRequestMapper` emits byte-identical `tools[]` regardless of caller list order.
 * - LiteRT conversation signatures are not invalidated by tool disclosure when no new
 *   callable native tool is introduced.
 */
class ToolsPrefixStabilityTest {
    @Test
    fun `GatewayRequestMapper tools JSON is byte-identical regardless of input ordering`() {
        val bundle =
            listOf(
                ToolDefinition.START_CODING_SESSION,
                ToolDefinition.LIST_CODING_ENVIRONMENTS,
                ToolDefinition.RUN_COMMAND,
                ToolDefinition.WEB_SEARCH,
                ToolDefinition.WEB_EXTRACT,
            )
        val reversed = bundle.reversed()
        val options = GenerationOptions(reasoningBudget = 0)

        fun toolsJson(availableTools: List<ToolDefinition>): String =
            GatewayRequestMapper
                .buildRequest(
                    modelId = "nemotron-test",
                    credentialId = null,
                    provider = null,
                    sessionMessages = emptyList(),
                    systemPrompt = "system",
                    contextSidecars = null,
                    availableTools = availableTools,
                    allowToolCall = true,
                    options = options,
                    openRouterRouting = null,
                ).toJson()["tools"]
                .toString()

        val turn1 = toolsJson(bundle)
        val turn2 = toolsJson(reversed)

        assertEquals(turn1, turn2)
    }

    @Test
    fun `RustLoopAgentLoopHost keeps wire tools byte-identical across mid-turn activations`() =
        runTest {
            val capturedToolsJson = mutableListOf<String>()
            val inner =
                object : RustCompatibleInferenceService {
                    override fun sendPrompt(
                        prompt: String,
                        closeConversation: Boolean,
                    ): Flow<InferenceEvent> = flowOf(InferenceEvent.Finished(ModelType.DEFAULT))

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
                        val toolsJson =
                            GatewayRequestMapper
                                .buildRequest(
                                    modelId = "nemotron-test",
                                    credentialId = null,
                                    provider = null,
                                    sessionMessages = sessionMessages,
                                    systemPrompt = systemPrompt,
                                    contextSidecars = contextSidecars,
                                    availableTools = availableTools,
                                    allowToolCall = allowToolCall,
                                    options = options,
                                    openRouterRouting = null,
                                ).toJson()["tools"]
                                .toString()
                        capturedToolsJson.add(toolsJson)
                        return AgentModelTurnResult(
                            assistantText = "ok",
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
                            host.completeModelTurn(
                                sessionMessages = emptyList(),
                                systemPrompt = "system",
                                activeToolNames = listOf("tool_discovery_tool", "web_search", "web_extract"),
                                allowToolCall = true,
                            )
                            host.executeTools(
                                listOf(
                                    AgentToolCall(
                                        callId = "call-1",
                                        name = ToolDefinition.SEARCH_TOOLS.name,
                                        argumentsJson = """{"capability":"search_chat_history"}""",
                                    ),
                                ),
                            )
                            host.completeModelTurn(
                                sessionMessages = emptyList(),
                                systemPrompt = "system",
                                activeToolNames =
                                    listOf(
                                        "tool_discovery_tool",
                                        "web_search",
                                        "web_extract",
                                        "search_chat_history",
                                    ),
                                allowToolCall = true,
                            )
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
                                ToolExecutionResult(request.toolName, """{"ok":true}""")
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
                    cacCodingGateWiring = CacCodingGateWiring(),
                    telemetry = FakeTelemetry(),
                )

            service
                .sendPrompt(
                    prompt = "write",
                    options =
                        GenerationOptions(
                            reasoningBudget = 0,
                            toolCatalog =
                                listOf(
                                    ToolDefinition.SEARCH_TOOLS.catalogEntry().copy(disclosureMode = ToolDisclosureMode.PRELOADED),
                                    ToolDefinition.WEB_SEARCH.catalogEntry().copy(disclosureMode = ToolDisclosureMode.PRELOADED),
                                    ToolDefinition.WEB_EXTRACT.catalogEntry().copy(disclosureMode = ToolDisclosureMode.PRELOADED),
                                    ToolDefinition.SEARCH_CHAT_HISTORY.catalogEntry().copy(
                                        disclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND,
                                    ),
                                ),
                            activeTools =
                                listOf(
                                    ToolDefinition.SEARCH_TOOLS,
                                    ToolDefinition.WEB_SEARCH,
                                    ToolDefinition.WEB_EXTRACT,
                                ),
                        ),
                ).toList()

            assertEquals(2, capturedToolsJson.size)
            assertEquals(
                capturedToolsJson[0],
                capturedToolsJson[1],
                "tools[] prefix must remain byte-identical across model turns within the prompt",
            )
        }

    @Test
    fun `LiteRT guard does not invalidate signature for non-callable extension discovery`() {
        val signature =
            ConversationSignature(
                modelType = ModelType.DEFAULT,
                configId = LocalModelConfigurationId("cfg"),
                thinkingEnabled = false,
                systemPrompt = "sys",
                temperature = 0.7,
                topP = 0.95,
                topK = 40,
                hasSearchTool = true,
                hasExtractTool = true,
                hasImageTool = false,
                hasMemoryTools = true,
                hasGetMessageContextTool = true,
                activeToolNamesKey = LiteRtNativeToolNames.CALLABLE.sorted().joinToString(","),
            )
        val signedNames = signature.activeToolNamesKey.split(',').toSet()
        val updatedActive = LiteRtNativeToolNames.CALLABLE.toList() + "mcp_remote_ext"
        val shouldInvalidate =
            updatedActive.any { name ->
                LiteRtNativeToolNames.isCallable(name) && name !in signedNames
            }

        assertNotNull(signature)
        assertEquals(false, shouldInvalidate)
    }
}
