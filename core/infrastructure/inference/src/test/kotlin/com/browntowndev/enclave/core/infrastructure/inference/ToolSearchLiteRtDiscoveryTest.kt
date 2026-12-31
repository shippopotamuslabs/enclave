// MockK is used only for LiteRT-LM SDK types (com.google.ai.edge.litertlm.*), a third-party SDK boundary.
@file:Suppress("ForbiddenMockKInTests")

package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode
import com.browntowndev.enclave.application.port.inference.Bm25OnlyEmbeddingEnginePort
import com.browntowndev.enclave.core.testing.FakeToolSearchResolverPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.application.usecase.chat.ToolSessionActivationRegistry
import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationCancellationGate
import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationSignatureCache
import com.browntowndev.enclave.core.infrastructure.inference.conversation.LiteRtNativeToolsets
import com.browntowndev.enclave.core.infrastructure.inference.conversation.LiteRtToolCallLoop
import com.browntowndev.enclave.core.infrastructure.inference.conversation.LiteRtTurnSnapshot
import com.browntowndev.enclave.core.infrastructure.inference.conversation.LiteRtToolContext
import com.browntowndev.enclave.core.infrastructure.inference.conversation.NativeToolTurnRecorder
import com.browntowndev.enclave.core.infrastructure.inference.conversation.NoopAgentPolicyPort
import com.browntowndev.enclave.core.infrastructure.inference.conversation.SystemPromptTemplates
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

class ToolSearchLiteRtDiscoveryTest {
    private val executorCalls = AtomicInteger(0)
    private lateinit var signatureCache: ConversationSignatureCache
    private lateinit var toolLoop: LiteRtToolCallLoop
    private lateinit var cancellationGate: ConversationCancellationGate

    @BeforeEach
    fun setUp() {
        executorCalls.set(0)
        val countingExecutor =
            object : ToolExecutorPort {
                override suspend fun execute(
                    request: com.browntowndev.enclave.domain.model.inference.ToolCallRequest,
                ): com.browntowndev.enclave.domain.model.inference.ToolExecutionResult {
                    executorCalls.incrementAndGet()
                    return com.browntowndev.enclave.domain.model.inference.ToolExecutionResult(
                        toolName = request.toolName,
                        resultJson = """{"ok":true}""",
                    )
                }
            }

        signatureCache = ConversationSignatureCache()
        cancellationGate = ConversationCancellationGate()
        cancellationGate.beginRequest()
        signatureCache.toolActivationRegistry =
            ToolSessionActivationRegistry(
                onActiveNamesUpdated = { names -> signatureCache.activeToolNames = names },
            )
        toolLoop =
            LiteRtToolCallLoop(
                cache = signatureCache,
                toolExecutor = countingExecutor,
                agentPolicyPort = NoopAgentPolicyPort,
                cancellationGate = cancellationGate,
                nativeToolTurnRecorder = NativeToolTurnRecorder(),
                searchToolsHostCoordinator =
                    SearchToolsHostCoordinator(
                        embeddingEngine = Bm25OnlyEmbeddingEnginePort,
                        toolSearchResolver = FakeToolSearchResolverPort(),
                    ),
            )
    }

    @Test
    fun `TSD-12 LiteRtToolCallLoop updates active names after search`() =
        runTest {
            signatureCache.toolActivationRegistry.seedTurn(
                listOf("tool_discovery_tool", "web_search", "web_extract"),
            )
            signatureCache.toolCatalog =
                listOf(
                    catalogEntry("tool_discovery_tool", ToolDisclosureMode.PRELOADED),
                    catalogEntry("web_search", ToolDisclosureMode.PRELOADED),
                    catalogEntry("web_extract", ToolDisclosureMode.PRELOADED),
                    catalogEntry("search_chat_history", ToolDisclosureMode.DISCLOSE_ON_DEMAND),
                )
            signatureCache.toolCallStrategy = ToolCallStrategy.LITE_RT_NATIVE

            val result =
                toolLoop.executeToolSafely(
                    ToolCallRequest(
                        toolName = ToolDefinition.SEARCH_TOOLS.name,
                        argumentsJson = """{"capability":"search_chat_history"}""",
                        provider = "LITERT",
                        modelType = ModelType.DEFAULT,
                        chatId = ChatId("chat"),
                        userMessageId = MessageId("user"),
                        assistantMessageId = MessageId("assistant"),
                    ),
                    turnContext = createToolContext(),
                )

            assertEquals(0, executorCalls.get())
            assertTrue(result.contains("\"status\":\"ok\""))
            assertEquals(
                listOf(
                    "tool_discovery_tool",
                    "web_search",
                    "web_extract",
                    "search_chat_history",
                    "search_chat",
                    "get_message_context",
                    "manage_memories",
                ),
                signatureCache.activeToolNames,
            )
        }

    @Test
    fun `LiteRT exposes canonical discovery tool name and capability parameter`() {
        val method =
            LiteRtNativeToolsets.LocalSearchToolsToolset::class.members
                .single { it.name == "tool_discovery_tool" }
        val javaMethod =
            LiteRtNativeToolsets.LocalSearchToolsToolset::class.java.declaredMethods
                .single { it.name == "tool_discovery_tool" }

        assertEquals(listOf("capability", "limit"), method.parameters.drop(1).map { it.name })
        assertTrue(
            requireNotNull(javaMethod.getAnnotation(com.google.ai.edge.litertlm.Tool::class.java)) {
                "tool_discovery_tool must expose a LiteRT Tool annotation"
            }.description.contains("Search hidden tool metadata"),
        )
        assertTrue(
            javaMethod.parameterAnnotations
                .first()
                .filterIsInstance<com.google.ai.edge.litertlm.ToolParam>()
                .single()
                .description
                .contains("Never a fact, question, topic, or web-search query"),
        )
        assertTrue(
            LiteRtNativeToolsets.LocalSearchToolsToolset::class.java.declaredMethods
                .none { it.name == "search_tools" },
        )
    }

    @Test
    fun `LiteRT web search directs models to call it without discovery`() {
        val javaMethod =
            LiteRtNativeToolsets.LocalSearchToolset::class.java.declaredMethods
                .single { it.name == "tavily_web_search" }
        val description =
            requireNotNull(javaMethod.getAnnotation(com.google.ai.edge.litertlm.Tool::class.java)) {
                "tavily_web_search must expose a LiteRT Tool annotation"
            }.description

        assertTrue(description.contains("current or explicitly requested online information"))
        assertTrue(description.contains("Use directly without tool_discovery_tool"))
    }

    @Test
    fun `search_tools discovery marks signature stale without closing conversation`() =
        runTest {
            val conversation = mockk<com.google.ai.edge.litertlm.Conversation>(relaxed = true)
            signatureCache.conversation = conversation
            signatureCache.currentSignature =
                com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationSignature(
                    modelType = ModelType.DEFAULT,
                    configId = com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId("cfg"),
                    thinkingEnabled = false,
                    systemPrompt = "sys",
                    temperature = 0.7,
                    topP = 0.95,
                    topK = 40,
                    hasSearchTool = true,
                    hasExtractTool = false,
                    hasImageTool = false,
                    hasMemoryTools = false,
                    hasGetMessageContextTool = false,
                    activeToolNamesKey = "tool_discovery_tool",
                )
            signatureCache.toolActivationRegistry =
                ToolSessionActivationRegistry(
                    onActiveNamesUpdated = { names -> signatureCache.activeToolNames = names },
                    onSearchDiscoveredNewTools = { signatureCache.currentSignature = null },
                )
            signatureCache.toolCatalog =
                listOf(
                    catalogEntry("tool_discovery_tool", ToolDisclosureMode.PRELOADED),
                    catalogEntry("search_chat_history", ToolDisclosureMode.DISCLOSE_ON_DEMAND),
                )

            toolLoop.handleToolSearch(
                argumentsJson = """{"capability":"nonexistent_capability"}""",
                turnContext = createToolContext(),
            )

            assertEquals(conversation, signatureCache.conversation)
            verify(exactly = 0) { conversation.close() }
            org.junit.jupiter.api.Assertions.assertNull(signatureCache.currentSignature)
        }

    private fun createToolContext(): LiteRtToolContext =
        LiteRtToolContext(
            toolArgumentsCodecPort = FakeToolArgumentsCodecPort(),
            modelType = ModelType.DEFAULT,
            chatId = null,
            userMessageId = null,
            toolLoop = toolLoop,
            turn =
                LiteRtTurnSnapshot(
                    requestId = cancellationGate.currentRequestId(),
                    systemPrompt = SystemPromptTemplates.DEFAULT,
                    contextWindow = ConversationSignatureCache.DEFAULT_CONTEXT_WINDOW,
                    history = signatureCache.history,
                    modelPath = signatureCache.currentModelPath,
                    latestAssistantMessageId = null,
                    toolCatalog = signatureCache.toolCatalog,
                    toolSearchIndex = signatureCache.toolSearchIndex,
                    toolCallStrategy = signatureCache.toolCallStrategy,
                    transientToolResultTokens = signatureCache.transientToolResultTokens.get(),
                ),
        )

    private fun catalogEntry(
        name: String,
        disclosureMode: ToolDisclosureMode,
    ): ToolCatalogEntry =
        ToolCatalogEntry(
            name = name,
            description = "$name description",
            disclosureMode = disclosureMode,
        )
}
