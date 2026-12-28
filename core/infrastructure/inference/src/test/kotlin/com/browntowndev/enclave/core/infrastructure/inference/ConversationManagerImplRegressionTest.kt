// MockK is used only for LiteRT-LM SDK types (com.google.ai.edge.litertlm.*), a third-party SDK boundary.
@file:Suppress("ForbiddenMockKInTests")

package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.core.testing.FakeToolSearchResolverPort
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.application.port.inference.AgentPolicyPort
import com.browntowndev.enclave.application.port.inference.AgentPolicyRepairResult
import com.google.ai.edge.litertlm.Conversation
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ConversationManagerImplRegressionTest {
    private val localModelRepository = FakeLocalModelPort()
    private val activeModelProvider = FakeActiveModelProvider()
    private val toolExecutor = FakeToolExecutor()

    private fun createManager(policy: AgentPolicyPort? = null): ConversationManagerImpl =
        ConversationManagerImpl(
            modelIntegrityVerifier = com.browntowndev.enclave.core.testing.FakeModelFileIntegrityVerifier(),
            monotonicToolActivation = InMemoryMonotonicToolActivationStore(),
            toolArgumentsCodecPort = FakeToolArgumentsCodecPort(),
            externalFilesDirectory = ExternalFilesDirectoryPort { null },
            imageToPngBytes = { error("No image expected") },
            localModelRepository = localModelRepository,
            activeModelProvider = activeModelProvider,
            toolExecutor = toolExecutor,
            embeddingEnginePort = FakeEmbeddingEngine(),
            toolSearchResolverPort = FakeToolSearchResolverPort(),
            agentPolicyPort = policy ?: com.browntowndev.enclave.core.infrastructure.inference.conversation.NoopAgentPolicyPort,
        )

    @Test
    fun `executeToolSafely returns synthetic error when policy disallows tool dispatch`() =
        runTest {
            val manager = createManager(policy = FakeAgentPolicyPort(allowTools = false))

            manager.beginGenerationRequest()
            val result =
                manager.executeToolSafelyForTest(
                    ToolCallRequest(
                        toolName = "web_search",
                        argumentsJson = """{"query":"latest android tool calling"}""",
                        provider = "LITERT",
                        modelType = ModelType.DEFAULT,
                    ),
                    manager.defaultTurnContextForTest(),
                )

            assertTrue(result.contains("Context window exceeded"))
            assertTrue(toolExecutor.executedRequests.isEmpty())
        }

    @Test
    fun `executeToolSafely feeds policy soft failure detection into later dispatch gate`() =
        runTest {
            val manager = createManager(policy = FakeAgentPolicyPort(maxAllowedStreak = 1u))
            toolExecutor.resultJson = """{"status":"error","message":"provider failed"}"""

            val request =
                ToolCallRequest(
                    toolName = "web_search",
                    argumentsJson = """{"query":"latest android tool calling"}""",
                    provider = "LITERT",
                    modelType = ModelType.DEFAULT,
                )

            manager.beginGenerationRequest()
            val turn = manager.defaultTurnContextForTest()
            val firstResult = manager.executeToolSafelyForTest(request, turn)
            val secondResult = manager.executeToolSafelyForTest(request, turn)

            assertEquals("""{"status":"error","message":"provider failed"}""", firstResult)
            assertTrue(secondResult.contains("Context window exceeded"))
            assertEquals(1, toolExecutor.executedRequests.size)
        }

    @Test
    fun `executeToolSafely does not log error when successful search query is error`() =
        runTest {
            withRecordingDebugLog { logging ->
                val resultJson = """{"chat_id":"chat-1","query":"error","total_results":0,"returned_results":0,"messages":[]}"""
                toolExecutor.resultJson = resultJson
                val manager = createManager()

                val result =
                    manager.executeToolSafelyForTest(
                        ToolCallRequest(
                            toolName = "search_chat",
                            argumentsJson = """{"chat_id":"chat-1","query":"error"}""",
                            provider = "LITERT",
                            modelType = ModelType.DEFAULT,
                        ),
                    )

                assertEquals(resultJson, result)
                assertTrue(
                    logging.errorCalls.none { (_, message) ->
                        message.contains("Native tool call returned error payload")
                    },
                )
            }
        }

    @Test
    fun `cancelProcess keeps cancellation latched and delegates to active port`() {
        val activeConversationPort = FakeLiteRtConversation()
        val manager = createManager()

        manager.conversationPort = activeConversationPort

        manager.cancelProcess()

        assertEquals(1, activeConversationPort.cancelProcessCount)
        assertTrue(manager.isCurrentGenerationCancelled())
        assertEquals(1, manager.cancellationEpoch.get())
    }

    @Test
    fun `closeConversation calls native close on active conversation and resets state`() =
        runTest {
            val liteRtConversation = mockk<Conversation>(relaxed = true)
            val manager = createManager()

            manager.conversation = liteRtConversation
            manager.conversationPort = FakeLiteRtConversation()

            manager.closeConversation()

            verify(exactly = 1) { liteRtConversation.close() }
            assertEquals(null, manager.conversation)
            assertEquals(null, manager.conversationPort)
        }

    private class FakeAgentPolicyPort(
        private val allowTools: Boolean = true,
        private val maxAllowedStreak: UInt = UInt.MAX_VALUE,
    ) : AgentPolicyPort {
        override fun repairTool(
            name: String,
            argsJson: String,
        toolNames: Collection<String>,
        ): AgentPolicyRepairResult = AgentPolicyRepairResult(resolvedName = name, argumentsJson = argsJson, confidence = 0.0f)

        override fun truncateResult(
            json: String,
            budgetBytes: ULong,
        ): String = json.take(budgetBytes.toInt())

        override fun shouldAllowTool(
            softFailureStreak: UInt,
            maxStreak: UInt,
        ): Boolean = allowTools && softFailureStreak < maxAllowedStreak

        override fun resultJsonLooksSoftFailure(json: String): Boolean = json.contains("\"status\":\"error\"")
    }
}
