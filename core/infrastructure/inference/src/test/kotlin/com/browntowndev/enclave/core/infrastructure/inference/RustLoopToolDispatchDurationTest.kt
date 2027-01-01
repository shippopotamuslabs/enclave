package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.application.usecase.chat.ToolSessionActivationRegistry
import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeDeviceEnvironmentPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.core.testing.FakeToolSearchResolverPort
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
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
import org.junit.jupiter.api.Assertions.assertFalse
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

    private class DecliningConfirmationPort : OutboundToolConfirmationPort {
        override val pendingRequest: MutableStateFlow<com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationRequest?> =
            MutableStateFlow(null)

        override suspend fun requestConfirmation(
            chatId: ChatId?,
            toolName: String,
        ): Boolean = false

        override fun resolve(
            requestId: String,
            approved: Boolean,
        ) = Unit
    }

    private class ThrowingConfirmationPort : OutboundToolConfirmationPort {
        override val pendingRequest: MutableStateFlow<com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationRequest?> =
            MutableStateFlow(null)

        override suspend fun requestConfirmation(
            chatId: ChatId?,
            toolName: String,
        ): Boolean = throw IllegalStateException("confirmation store unavailable")

        override fun resolve(
            requestId: String,
            approved: Boolean,
        ) = Unit
    }

    private fun dispatch(
        agentLoopPort: com.browntowndev.enclave.application.port.inference.AgentLoopPort = FakeAgentLoopPort(),
        lifecycle: FakeCacSessionLifecyclePort = FakeCacSessionLifecyclePort(),
        confirmationPort: OutboundToolConfirmationPort = ApprovingConfirmationPort(),
    ): RustLoopToolDispatch =
        RustLoopToolDispatch(
            core =
                RustLoopToolCore(
                    toolExecutor = toolExecutor,
                    provider = "TEST",
                    modelType = ModelType.DEFAULT,
                    toolActivationRegistry = ToolSessionActivationRegistry(),
                ),
            services =
                RustLoopToolServices(
                    searchToolsHostCoordinator =
                        SearchToolsHostCoordinator(FakeEmbeddingEngine(), FakeToolSearchResolverPort()),
                    deviceEnvironmentRepository = deviceEnvironment,
                    agentLoopPort = agentLoopPort,
                    cacCodingToolGate =
                        CacCodingToolGate(
                            lifecycle,
                            confirmationPort,
                            FakeEntitlementPort(EntitlementState.Entitled()),
                        ),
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
            assertTrue(result.resultJson.contains(""""tool":"web_search""""), result.resultJson)
            assertNotNull(result.durationMs)
            assertTrue(toolExecutor.executedRequests.isEmpty())
        }

    @Test
    fun `offline coding tool error names the rejected coding tool`() =
        runTest {
            deviceEnvironment.networkAvailable = false

            val result =
                dispatch().executeOneTool(
                    AgentToolCall("c1", ToolDefinition.START_CODING_SESSION.name, """{}"""),
                    options(),
                )

            assertTrue(result.softFailure)
            assertTrue(result.resultJson.contains("network_unavailable"), result.resultJson)
            assertTrue(result.resultJson.contains(""""tool":"start_coding_session""""), result.resultJson)
            assertTrue(result.resultJson.contains("start_coding_session requires internet access"), result.resultJson)
            assertFalse(result.resultJson.contains("Web search and X tools"), result.resultJson)
            assertTrue(toolExecutor.executedRequests.isEmpty())
        }

    // ENC-1319: a gate throw must never escape dispatch. The producer
    // channel dies on an escaped throw and the turn settles as Error, so
    // dispatch converts any gate failure into a soft-fail result and the
    // next tool call in the turn still runs.

    @Test
    fun `approved start with failing createAndBind soft-fails at dispatch and the turn continues`() =
        runTest {
            val lifecycle = FakeCacSessionLifecyclePort()
            lifecycle.createAndBindFailure = CacRemoteException.Unauthorized
            toolExecutor.resultJson = """{"ok":true}"""

            val result =
                dispatch(lifecycle = lifecycle).executeOneTool(
                    AgentToolCall(
                        "c1",
                        ToolDefinition.START_CODING_SESSION.name,
                        """{"environment":"python-documents-data"}""",
                    ),
                    options(),
                )

            assertTrue(result.softFailure, result.resultJson)
            assertTrue(result.resultJson.contains("cac_unauthorized"), result.resultJson)
            assertTrue(toolExecutor.executedRequests.isEmpty())

            val next =
                dispatch(lifecycle = lifecycle).executeOneTool(
                    AgentToolCall("c2", ToolDefinition.WEB_SEARCH.name, """{"query":"cats"}"""),
                    options(),
                )
            assertEquals("""{"ok":true}""", next.resultJson)
            assertEquals(1, toolExecutor.executedRequests.size)
        }

    @Test
    fun `denied start lands as a soft-fail tool result at dispatch`() =
        runTest {
            val result =
                dispatch(confirmationPort = DecliningConfirmationPort()).executeOneTool(
                    AgentToolCall(
                        "c1",
                        ToolDefinition.START_CODING_SESSION.name,
                        """{"environment":"python-documents-data"}""",
                    ),
                    options(),
                )

            assertTrue(result.softFailure, result.resultJson)
            assertTrue(
                result.resultJson.contains("coding_session_confirmation_declined"),
                result.resultJson,
            )
            assertTrue(toolExecutor.executedRequests.isEmpty())
        }

    @Test
    fun `a throwing confirmation port soft-fails at dispatch instead of escaping`() =
        runTest {
            val result =
                dispatch(confirmationPort = ThrowingConfirmationPort()).executeOneTool(
                    AgentToolCall(
                        "c1",
                        ToolDefinition.START_CODING_SESSION.name,
                        """{"environment":"python-documents-data"}""",
                    ),
                    options(),
                )

            assertTrue(result.softFailure, result.resultJson)
            assertTrue(result.resultJson.contains("tool_execution_failed"), result.resultJson)
            assertTrue(toolExecutor.executedRequests.isEmpty())
        }
}
