package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.application.usecase.chat.ToolSessionActivationRegistry
import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeDeviceEnvironmentPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.core.testing.FakeToolSearchResolverPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RustLoopToolDispatchDurationTest {
    private val toolExecutor = FakeToolExecutor()
    private val deviceEnvironment = FakeDeviceEnvironmentPort()

    private class ApprovingConfirmationPort : OutboundToolConfirmationPort {
        override val pendingRequest: MutableStateFlow<com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationRequest?> =
            MutableStateFlow(null)

        override suspend fun requestConfirmation(
            chatId: ChatId?,
            toolName: String,
        ): Boolean = true

        override fun resolve(
            requestId: String,
            approved: Boolean,
        ) = Unit
    }

    private class ContextReferenceAgentLoopPort :
        com.browntowndev.enclave.application.port.inference.AgentLoopPort {
        override fun execute(
            initialMessages: List<com.browntowndev.enclave.domain.model.chat.ChatMessage>,
            config: com.browntowndev.enclave.domain.model.inference.AgentLoopConfig,
            sessionContext: com.browntowndev.enclave.domain.model.inference.AgentLoopSessionContext,
            host: com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks,
        ) = kotlinx.coroutines.flow.emptyFlow<com.browntowndev.enclave.application.port.inference.AgentLoopEvent>()

        override suspend fun readContextReference(referenceId: String): String = "context-content-$referenceId"
    }

    private fun dispatch(
        agentLoopPort: com.browntowndev.enclave.application.port.inference.AgentLoopPort = FakeAgentLoopPort(),
    ): RustLoopToolDispatch =
        RustLoopToolDispatch(
            toolExecutor = toolExecutor,
            loggingPort = FakeLoggingPort(),
            provider = "TEST",
            modelType = ModelType.DEFAULT,
            toolActivationRegistry = ToolSessionActivationRegistry(),
            searchToolsHostCoordinator =
                SearchToolsHostCoordinator(FakeEmbeddingEngine(), FakeToolSearchResolverPort()),
            deviceEnvironmentRepository = deviceEnvironment,
            agentLoopPort = agentLoopPort,
            cacCodingToolGate =
                CacCodingToolGate(
                    FakeCacSessionLifecyclePort(),
                    ApprovingConfirmationPort(),
                    FakeLoggingPort(),
                    FakeEntitlementPort(EntitlementState.Entitled()),
                ),
        )

    private fun options(chatId: ChatId? = ChatId("chat-1")) =
        GenerationOptions(
            reasoningBudget = 0,
            chatId = chatId,
            toolCatalog = listOf(ToolDefinition.WEB_SEARCH.catalogEntry()),
            activeTools = listOf(ToolDefinition.WEB_SEARCH),
        )

    @Test
    fun `routed tool call carries measured duration`() =
        runTest {
            toolExecutor.resultJson = """{"ok":true}"""

            val result =
                dispatch().executeOneTool(
                    AgentToolCall("c1", ToolDefinition.WEB_SEARCH.name, """{"query":"cats"}"""),
                    options(),
                )

            assertEquals("""{"ok":true}""", result.resultJson)
            assertNotNull(result.durationMs)
            assertTrue(result.durationMs!! >= 0L)
            assertEquals(1, toolExecutor.executedRequests.size)
        }

    @Test
    fun `cac gate call carries measured duration without reaching executor`() =
        runTest {
            val result =
                dispatch().executeOneTool(
                    AgentToolCall("c1", ToolDefinition.RUN_COMMAND.name, """{"command":"ls"}"""),
                    options(),
                )

            assertTrue(result.softFailure, result.resultJson)
            assertNotNull(result.durationMs)
            assertTrue(result.durationMs!! >= 0L)
            assertTrue(toolExecutor.executedRequests.isEmpty())
        }

    @Test
    fun `tool discovery call carries measured duration`() =
        runTest {
            val result =
                dispatch().executeOneTool(
                    AgentToolCall("c1", ToolDefinition.SEARCH_TOOLS.name, """{"query":"web search"}"""),
                    options(),
                )

            assertNotNull(result.durationMs)
            assertTrue(toolExecutor.executedRequests.isEmpty())
        }

    @Test
    fun `read context reference call carries measured duration`() =
        runTest {
            val result =
                dispatch(agentLoopPort = ContextReferenceAgentLoopPort()).executeOneTool(
                    AgentToolCall("c1", ToolDefinition.READ_CONTEXT_REFERENCE.name, """{"reference_id":"ref-1"}"""),
                    options(),
                )

            assertEquals("context-content-ref-1", result.resultJson)
            assertNotNull(result.durationMs)
        }

    @Test
    fun `offline synthetic soft fail carries measured duration`() =
        runTest {
            deviceEnvironment.networkAvailable = false

            val result =
                dispatch().executeOneTool(
                    AgentToolCall("c1", ToolDefinition.WEB_SEARCH.name, """{"query":"cats"}"""),
                    options(),
                )

            assertTrue(result.softFailure)
            assertTrue(result.resultJson.contains("network_unavailable"), result.resultJson)
            assertNotNull(result.durationMs)
            assertTrue(toolExecutor.executedRequests.isEmpty())
        }
}
