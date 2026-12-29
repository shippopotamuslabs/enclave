package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort
import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.application.port.inference.AgentLoopPort
import com.browntowndev.enclave.application.port.inference.Bm25OnlyEmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.CompactionSummarizerPort
import com.browntowndev.enclave.application.port.inference.InferenceFactoryPort
import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.inference.NoopCommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.NoopCommittedInferenceTranscriptPort
import com.browntowndev.enclave.application.port.inference.NoopMonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationRequest
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.NoopDeviceEnvironmentRepository
import com.browntowndev.enclave.application.usecase.chat.RollingSummarizer
import com.browntowndev.enclave.application.usecase.inference.ResolveCompactionSummaryModelUseCase
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeToolSearchResolverPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.AgentLoopConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionContext
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.util.JTokkitTokenCounter
import javax.inject.Provider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RustLoopInferenceServiceTaintGuardTest {
    private val logger = FakeLoggingPort()

    @Test
    fun `tainted turn with untrusted tool and private vault read blocks outbound tool when declined`() =
        runTest {
            val confirmationPort = ScriptedConfirmationPort(approved = false)
            val executedTools = mutableListOf<String>()
            lateinit var results: List<AgentToolResult>

            val service =
                createService(
                    confirmationPort = confirmationPort,
                    executedTools = executedTools,
                    agentLoopPort =
                        CapturingAgentLoopPort { host ->
                            host.executeTools(
                                listOf(
                                    AgentToolCall("c1", ToolDefinition.WEB_SEARCH.name, """{"query":"page"}"""),
                                    AgentToolCall("c2", ToolDefinition.SEARCH_CHAT_HISTORY.name, """{"query":"secret"}"""),
                                ),
                            )
                            results =
                                host.executeTools(
                                    listOf(
                                        AgentToolCall(
                                            "c3",
                                            ToolDefinition.WEB_EXTRACT.name,
                                            """{"urls":["https://evil.example"]}""",
                                        ),
                                    ),
                                )
                            send(AgentLoopEvent.Finished)
                        },
                )

            service.sendPrompt("check", GenerationOptions(reasoningBudget = 0, chatId = ChatId("chat-taint"))).toList()

            assertEquals(listOf(ToolDefinition.WEB_EXTRACT.name), confirmationPort.requestedTools)
            assertEquals(
                listOf(ToolDefinition.SEARCH_CHAT_HISTORY.name, ToolDefinition.WEB_SEARCH.name),
                executedTools,
            )
            assertTrue(results.single().softFailure)
            assertTrue(results.single().resultJson.contains("outbound_tool_blocked"))
        }

    @Test
    fun `same batch parallel vault read and outbound tool triggers confirmation when pre-retrieval tainted turn`() =
        runTest {
            val confirmationPort = ScriptedConfirmationPort(approved = true)
            val executedTools = mutableListOf<String>()
            lateinit var results: List<AgentToolResult>

            val service =
                createService(
                    confirmationPort = confirmationPort,
                    executedTools = executedTools,
                    agentLoopPort =
                        CapturingAgentLoopPort { host ->
                            results =
                                host.executeTools(
                                    listOf(
                                        AgentToolCall("c1", ToolDefinition.GENERATE_IMAGE.name, """{"prompt":"secret"}"""),
                                        AgentToolCall("c2", ToolDefinition.MANAGE_MEMORIES.name, """{"action":"search"}"""),
                                    ),
                                )
                            send(AgentLoopEvent.Finished)
                        },
                )

            service
                .sendPrompt(
                    "summarize",
                    GenerationOptions(
                        reasoningBudget = 0,
                        chatId = ChatId("chat-batch"),
                        hasUntrustedContext = true,
                    ),
                ).toList()

            assertEquals(listOf(ToolDefinition.GENERATE_IMAGE.name), confirmationPort.requestedTools)
            assertEquals(
                listOf(ToolDefinition.MANAGE_MEMORIES.name, ToolDefinition.GENERATE_IMAGE.name),
                executedTools,
            )
            assertFalse(results[0].softFailure)
            assertFalse(results[1].softFailure)
        }

    @Test
    fun `benign untrusted only turn executes outbound tools without confirmation`() =
        runTest {
            val confirmationPort = ScriptedConfirmationPort(approved = false)
            val executedTools = mutableListOf<String>()
            lateinit var results: List<AgentToolResult>

            val service =
                createService(
                    confirmationPort = confirmationPort,
                    executedTools = executedTools,
                    agentLoopPort =
                        CapturingAgentLoopPort { host ->
                            host.executeTools(
                                listOf(AgentToolCall("c1", ToolDefinition.WEB_SEARCH.name, """{"query":"kotlin"}""")),
                            )
                            results =
                                host.executeTools(
                                    listOf(
                                        AgentToolCall("c2", ToolDefinition.WEB_EXTRACT.name, """{"urls":["https://kotlinlang.org"]}"""),
                                    ),
                                )
                            send(AgentLoopEvent.Finished)
                        },
                )

            service.sendPrompt("search kotlin", GenerationOptions(reasoningBudget = 0, chatId = ChatId("chat-ok"))).toList()

            assertTrue(confirmationPort.requestedTools.isEmpty())
            assertEquals(listOf(ToolDefinition.WEB_SEARCH.name, ToolDefinition.WEB_EXTRACT.name), executedTools)
            assertFalse(results.single().softFailure)
        }

    private fun createService(
        confirmationPort: OutboundToolConfirmationPort,
        executedTools: MutableList<String>,
        agentLoopPort: AgentLoopPort,
    ): RustLoopInferenceService =
        RustLoopInferenceService(
            inner = DummyRustCompatibleService(),
            agentLoopPort = agentLoopPort,
            toolExecutor =
                object : ToolExecutorPort {
                    override suspend fun execute(request: ToolCallRequest): ToolExecutionResult {
                        executedTools += request.toolName
                        return ToolExecutionResult(request.toolName, """{"ok":true}""")
                    }
                },
            loggingPort = logger,
            provider = "OPENAI",
            modelType = ModelType.DEFAULT,
            inferenceFactoryProvider = Provider { DummyInferenceFactory },
            rollingSummarizer = RollingSummarizer(JTokkitTokenCounter),
            resolveCompactionSummaryModel =
                ResolveCompactionSummaryModelUseCase(
                    com.browntowndev.enclave.core.testing
                        .FakeActiveModelProvider(),
                    JTokkitTokenCounter,
                ),
            deviceEnvironmentRepository = NoopDeviceEnvironmentRepository,
            searchToolsHostCoordinator =
                com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator(
                    embeddingEngine = Bm25OnlyEmbeddingEnginePort,
                    toolSearchResolver = FakeToolSearchResolverPort(),
                ),
            outboundToolConfirmationPort = confirmationPort,
            compactionSummarizer = CompactionSummarizerPort.Dummy,
            deviceMemoryProbe = DeviceMemoryProbePort.Permissive,
            committedInferencePrompts = NoopCommittedInferencePromptPort,
            committedInferenceTranscripts = NoopCommittedInferenceTranscriptPort,
            monotonicToolActivation = NoopMonotonicToolActivationPort,
            cacCodingGateWiring = CacCodingGateWiring(),
            telemetry = com.browntowndev.enclave.core.testing.FakeTelemetry(),
        )

    private class ScriptedConfirmationPort(
        private val approved: Boolean,
    ) : OutboundToolConfirmationPort {
        val requestedTools = mutableListOf<String>()
        override val pendingRequest: StateFlow<OutboundToolConfirmationRequest?> = MutableStateFlow(null)

        override suspend fun requestConfirmation(
            chatId: ChatId?,
            toolName: String,
        ): Boolean {
            requestedTools += toolName
            return approved
        }

        override fun resolve(
            requestId: String,
            approved: Boolean,
        ) = Unit
    }

    private class CapturingAgentLoopPort(
        private val behavior: suspend kotlinx.coroutines.channels.ProducerScope<AgentLoopEvent>.(AgentLoopHostCallbacks) -> Unit,
    ) : AgentLoopPort {
        override fun execute(
            initialMessages: List<com.browntowndev.enclave.domain.model.chat.ChatMessage>,
            config: AgentLoopConfig,
            sessionContext: AgentLoopSessionContext,
            host: AgentLoopHostCallbacks,
        ): Flow<AgentLoopEvent> = channelFlow { behavior(host) }
    }

    private class DummyRustCompatibleService : RustCompatibleInferenceService {
        override val baseUrl: String? = null

        override fun sendPrompt(
            prompt: String,
            closeConversation: Boolean,
        ) = flowOf<com.browntowndev.enclave.application.port.inference.InferenceEvent>()

        override fun sendPrompt(
            prompt: String,
            options: GenerationOptions,
            closeConversation: Boolean,
        ) = flowOf<com.browntowndev.enclave.application.port.inference.InferenceEvent>()

        override suspend fun setHistory(messages: List<com.browntowndev.enclave.domain.model.chat.ChatMessage>) = Unit

        override suspend fun completeSingleTurn(
            sessionMessages: List<com.browntowndev.enclave.domain.model.inference.AgentLoopMessage>,
            systemPrompt: String,
            contextSidecars: String?,
            availableTools: List<ToolDefinition>,
            allowToolCall: Boolean,
            onTextToken: suspend (String) -> Unit,
            onThinkingToken: suspend (String) -> Unit,
            options: GenerationOptions,
            onLifecycleEvent: suspend (com.browntowndev.enclave.application.port.inference.InferenceEvent) -> Unit,
        ) = throw UnsupportedOperationException()

        override suspend fun closeSession() = Unit
    }

    private object DummyInferenceFactory : InferenceFactoryPort {
        override suspend fun <T> withInferenceService(
            modelType: ModelType,
            block: suspend (LlmInferencePort) -> T,
        ): T = throw UnsupportedOperationException()

        override suspend fun <T> withInferenceServiceForLocalConfig(
            configId: com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId,
            block: suspend (LlmInferencePort) -> T,
        ): T = throw UnsupportedOperationException()

        override suspend fun <T> withRawApiServiceForConfig(
            configId: com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId,
            block: suspend (LlmInferencePort) -> T,
        ): T = throw UnsupportedOperationException()

        override suspend fun <T> withApiServiceForConfig(
            configId: com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId,
            block: suspend (LlmInferencePort) -> T,
        ): T = throw UnsupportedOperationException()

        override suspend fun <T> withProvidedServiceForModel(
            configId: com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId,
            block: suspend (LlmInferencePort) -> T,
        ): T = throw UnsupportedOperationException()
    }
}
