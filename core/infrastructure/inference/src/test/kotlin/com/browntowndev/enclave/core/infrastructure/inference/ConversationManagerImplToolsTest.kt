package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.core.testing.FakeToolSearchResolverPort
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ExtractDepth
import com.browntowndev.enclave.domain.model.inference.LiteRtNativeToolNames
import com.browntowndev.enclave.domain.model.inference.ExtractFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.SearchChatHistoryParams
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode
import com.browntowndev.enclave.application.port.inference.Bm25OnlyEmbeddingEnginePort
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.application.usecase.chat.ToolSessionActivationRegistry
import com.browntowndev.enclave.core.infrastructure.inference.conversation.CompletedNativeToolTurn
import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationCancellationGate
import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationSignatureCache
import com.browntowndev.enclave.core.infrastructure.inference.conversation.LiteRtNativeToolsets
import com.browntowndev.enclave.core.infrastructure.inference.conversation.LiteRtToolCallLoop
import com.browntowndev.enclave.core.infrastructure.inference.conversation.LiteRtTurnSnapshot
import com.browntowndev.enclave.core.infrastructure.inference.conversation.LiteRtToolContext
import com.browntowndev.enclave.core.infrastructure.inference.conversation.NativeToolTurnRecorder
import com.browntowndev.enclave.core.infrastructure.inference.conversation.SystemPromptTemplates
import com.browntowndev.enclave.core.infrastructure.inference.conversation.NoopAgentPolicyPort
import com.browntowndev.enclave.domain.model.inference.WebExtractParams
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class ConversationManagerImplToolsTest {
    private val localModelRepository = FakeLocalModelPort()
    private val activeModelProvider = FakeActiveModelProvider()
    private val toolExecutor = FakeToolExecutor()
    private val toolArgumentsCodecPort = FakeToolArgumentsCodecPort()

    private lateinit var manager: ConversationManagerImpl
    private lateinit var toolLoop: LiteRtToolCallLoop
    private lateinit var signatureCache: ConversationSignatureCache
    private lateinit var cancellationGate: ConversationCancellationGate
    private lateinit var nativeToolTurnRecorder: NativeToolTurnRecorder

    @BeforeEach
    fun setUp() {
        manager =
            ConversationManagerImpl(
                modelIntegrityVerifier = com.browntowndev.enclave.core.testing.FakeModelFileIntegrityVerifier(),
                monotonicToolActivation = InMemoryMonotonicToolActivationStore(),
                toolArgumentsCodecPort = toolArgumentsCodecPort,
                externalFilesDirectory = ExternalFilesDirectoryPort { null },
                imageToPngBytes = { error("No image expected") },
                localModelRepository = localModelRepository,
                activeModelProvider = activeModelProvider,
                toolExecutor = toolExecutor,
                embeddingEnginePort = Bm25OnlyEmbeddingEnginePort,
                toolSearchResolverPort = FakeToolSearchResolverPort(),
            )

        signatureCache = ConversationSignatureCache()
        cancellationGate = ConversationCancellationGate()
        cancellationGate.beginRequest()
        signatureCache.toolActivationRegistry =
            ToolSessionActivationRegistry(
                onActiveNamesUpdated = { names -> signatureCache.activeToolNames = names },
            )
        nativeToolTurnRecorder = NativeToolTurnRecorder()
        toolLoop =
            LiteRtToolCallLoop(
                cache = signatureCache,
                toolExecutor = toolExecutor,
                agentPolicyPort = NoopAgentPolicyPort,
                cancellationGate = cancellationGate,
                nativeToolTurnRecorder = nativeToolTurnRecorder,
                searchToolsHostCoordinator =
                    SearchToolsHostCoordinator(
                        embeddingEngine = Bm25OnlyEmbeddingEnginePort,
                        toolSearchResolver = FakeToolSearchResolverPort(),
                    ),
            )
    }

    @Test
    fun `LTD-12 LiteRT native toolset list expands after search_tools`() =
        runTest {
            signatureCache.toolActivationRegistry.seedTurn(
                listOf("tool_discovery_tool", "web_search", "web_extract"),
            )
            signatureCache.toolCatalog =
                listOf(
                    catalogEntry("tool_discovery_tool", ToolDisclosureMode.PRELOADED),
                    catalogEntry("web_search", ToolDisclosureMode.PRELOADED),
                    catalogEntry("web_extract", ToolDisclosureMode.PRELOADED),
                    catalogEntry("append_blocks", ToolDisclosureMode.DISCLOSE_ON_DEMAND),
                )
            signatureCache.toolCallStrategy = ToolCallStrategy.LITE_RT_NATIVE
            val searchResult =
                toolLoop.handleToolSearch(
                    argumentsJson = """{"capability":"append_blocks","limit":"5"}""",
                    turnContext = createToolContext(),
                )
            val toolsets =
                LiteRtNativeToolsets.buildToolList(
                    activeToolNames = signatureCache.activeToolNames,
                    context = createToolContext(),
                )
            val callableNames = toolsets.flatMap { toolset -> toolset.javaClass.methods.map { it.name } }

            assertTrue(searchResult.contains("\"activated_tools\":[\"append_blocks\"]"))
            assertEquals(
                listOf(
                    "tool_discovery_tool",
                    "web_search",
                    "web_extract",
                    "append_blocks",
                    "start_artifact",
                    "search_current_artifact",
                ),
                signatureCache.activeToolNames,
            )
            assertEquals(
                listOf(
                    ToolDefinition.APPEND_BLOCKS.name,
                    ToolDefinition.SEARCH_CURRENT_ARTIFACT.name,
                    ToolDefinition.START_ARTIFACT.name,
                    "tool_discovery_tool",
                    "tavily_extract",
                    "tavily_web_search",
                ),
                callableNames
                    .filter {
                        it in
                            listOf(
                                "tool_discovery_tool",
                                "tavily_web_search",
                                "tavily_extract",
                                ToolDefinition.APPEND_BLOCKS.name,
                                ToolDefinition.START_ARTIFACT.name,
                                ToolDefinition.SEARCH_CURRENT_ARTIFACT.name,
                            )
                    },
            )
        }

    @Test
    fun `buildToolList builds exactly one toolset for each CALLABLE name and none for any other tool`() {
        // ENC-985: LiteRtNativeToolNames.CALLABLE (domain) and the toolset
        // branches in LiteRtNativeToolsets must never drift apart.
        val toolContext = createToolContext()

        LiteRtNativeToolNames.CALLABLE.forEach { name ->
            val toolsets = LiteRtNativeToolsets.buildToolList(listOf(name), toolContext)
            assertEquals(1, toolsets.size, "$name should build exactly one native toolset")
        }

        val allAtOnce = LiteRtNativeToolsets.buildToolList(LiteRtNativeToolNames.CALLABLE.toList(), toolContext)
        assertEquals(LiteRtNativeToolNames.CALLABLE.size, allAtOnce.size)

        ToolDefinition.ALL_TOOLS.map { it.name }.filter { it !in LiteRtNativeToolNames.CALLABLE }.forEach { name ->
            val toolsets = LiteRtNativeToolsets.buildToolList(listOf(name), toolContext)
            assertTrue(toolsets.isEmpty(), "$name is not LiteRT-native callable and must build no toolset")
        }
    }

    @Test
    fun `buildToolList order is deterministic across activation orderings for cache stability`() {
        val toolContext = createToolContext()
        val orderA = listOf("web_search", "tool_discovery_tool", "append_blocks", "web_extract")
        val orderB = listOf("append_blocks", "web_extract", "tool_discovery_tool", "web_search")

        val toolsetsA = LiteRtNativeToolsets.buildToolList(orderA, toolContext)
        val toolsetsB = LiteRtNativeToolsets.buildToolList(orderB, toolContext)

        val classNamesA = toolsetsA.map { it.javaClass.simpleName }
        val classNamesB = toolsetsB.map { it.javaClass.simpleName }

        assertEquals(classNamesA, classNamesB)
        assertEquals(
            listOf(
                "LocalAppendBlocksToolset",
                "LocalSearchToolsToolset",
                "LocalExtractToolset",
                "LocalSearchToolset",
            ),
            classNamesA,
        )
    }

    @Test
    fun `LocalSearchChatHistoryToolset splits multiple queries correctly`() =
        runTest {
            val toolset = createSearchChatHistoryToolset()

            val searchMethod = toolset.javaClass.getDeclaredMethod("search_chat_history", String::class.java)

            toolExecutor.resultJson = "{\"results\":[]}"

            searchMethod.invoke(toolset, "query1, query2 ,  query3")

            val request = toolExecutor.executedRequests.single()
            // Wire JSON is owned by the infrastructure codec (ENC-686); the
            // toolset must encode through the port with split queries.
            assertEquals(
                listOf(SearchChatHistoryParams(queries = listOf("query1", "query2", "query3"))),
                toolArgumentsCodecPort.encodedParams,
            )
            assertEquals(toolArgumentsCodecPort.encodeResult, request.argumentsJson)
        }

    @Test
    fun `LocalExtractToolset parses URLs correctly`() =
        runTest {
            val toolset = createExtractToolset()

            val extractMethod =
                toolset.javaClass.getDeclaredMethod(
                    "tavily_extract",
                    String::class.java,
                    String::class.java,
                    String::class.java,
                )

            toolExecutor.resultJson = "{\"results\":[]}"

            extractMethod.invoke(toolset, "[\"https://example.com\", \"https://google.com\"]", "advanced", "markdown")

            val request = toolExecutor.executedRequests.single()
            assertEquals(
                listOf(
                    WebExtractParams(
                        urls = listOf("https://example.com", "https://google.com"),
                        extract_depth = ExtractDepth.advanced,
                        format = ExtractFormat.markdown,
                    ),
                ),
                toolArgumentsCodecPort.encodedParams,
            )
            assertEquals(toolArgumentsCodecPort.encodeResult, request.argumentsJson)
        }

    @Test
    fun `executeToolSafely handles tool execution failure and returns error JSON`() =
        runTest {
            withRecordingDebugLog { logging ->
                toolExecutor.failure = RuntimeException("Network error")

                val request =
                    com.browntowndev.enclave.domain.model.inference.ToolCallRequest(
                        toolName = "web_search",
                        argumentsJson = "{\"query\":\"test\"}",
                        provider = "LITERT",
                        modelType = ModelType.DEFAULT,
                    )

                val result = manager.executeToolSafelyForTest(request)

                assertTrue(result.contains("tool_execution_failed"))
                assertTrue(result.contains("Network error"))
                assertTrue(logging.errorCalls.isNotEmpty())
            }
        }

    @Test
    fun `executeToolSafely records the completed native tool turn until the next turn begins`() =
        runTest {
            toolExecutor.resultJson = """{"hits":1}"""
            val request =
                com.browntowndev.enclave.domain.model.inference.ToolCallRequest(
                    toolName = "web_search",
                    argumentsJson = """{"query":"play"}""",
                    provider = "LITERT",
                    modelType = ModelType.DEFAULT,
                )

            val result = manager.executeToolSafelyForTest(request)

            // Replay uses the native @Tool name, not the canonical executor name.
            assertEquals(
                listOf(CompletedNativeToolTurn("tavily_web_search", """{"query":"play"}""", result)),
                manager.completedNativeToolTurns(),
            )
            manager.beginGenerationRequest()
            assertTrue(manager.completedNativeToolTurns().isEmpty())
        }

    @Test
    fun `executeToolSafely records the tool_discovery_tool turn until the next turn begins`() =
        runTest {
            val request =
                com.browntowndev.enclave.domain.model.inference.ToolCallRequest(
                    toolName = ToolDefinition.SEARCH_TOOLS.name,
                    argumentsJson = """{"capability":"append_blocks","limit":"5"}""",
                    provider = "LITERT",
                    modelType = ModelType.DEFAULT,
                )

            val result = manager.executeToolSafelyForTest(request)

            assertEquals(
                listOf(CompletedNativeToolTurn(ToolDefinition.SEARCH_TOOLS.name, request.argumentsJson, result)),
                manager.completedNativeToolTurns(),
            )
            manager.beginGenerationRequest()
            assertTrue(manager.completedNativeToolTurns().isEmpty())
        }

    @Test
    fun `native toolset dispatch records web_search under its tavily name`() =
        runTest {
            toolExecutor.resultJson = """{"hits":1}"""
            val toolsets = LiteRtNativeToolsets.buildToolList(listOf("web_search"), createToolContext())
            val search = toolsets.single() as LiteRtNativeToolsets.LocalSearchToolset

            val result = search.tavily_web_search("play")

            val recorded = nativeToolTurnRecorder.snapshot()
            assertEquals(1, recorded.size)
            assertEquals("tavily_web_search", recorded.single().toolName)
            assertEquals(result, recorded.single().resultJson)
            assertEquals(toolArgumentsCodecPort.encodeResult, recorded.single().argumentsJson)
        }

    @Test
    fun `native dispatch records a request-build failure as a completed turn`() =
        runTest {
            val toolsets = LiteRtNativeToolsets.buildToolList(listOf("web_extract"), createToolContext())
            val extract = toolsets.single() as LiteRtNativeToolsets.LocalExtractToolset

            val result = extract.tavily_extract(urls = "[]", extract_depth = "bogus")

            assertTrue(result.contains("tool_execution_failed"))
            assertTrue(toolExecutor.executedRequests.isEmpty())
            assertEquals(
                listOf(CompletedNativeToolTurn("tavily_extract", "", result)),
                nativeToolTurnRecorder.snapshot(),
            )
        }

    @Test
    fun `search_tools returns no activation for tools absent from turn catalog`() =
        runTest {
            signatureCache.toolActivationRegistry.seedTurn(
                listOf("tool_discovery_tool", "web_search", "web_extract"),
            )
            signatureCache.toolCatalog =
                listOf(
                    catalogEntry("tool_discovery_tool", ToolDisclosureMode.PRELOADED),
                    catalogEntry("web_search", ToolDisclosureMode.PRELOADED),
                    catalogEntry("web_extract", ToolDisclosureMode.PRELOADED),
                    catalogEntry("append_blocks", ToolDisclosureMode.DISCLOSE_ON_DEMAND),
                )

            val searchResult =
                toolLoop.handleToolSearch(
                    argumentsJson = """{"capability":"xyzzy_nonexistent_capability_token","limit":"5"}""",
                    turnContext = createToolContext(),
                )

            assertTrue(searchResult.contains("\"status\":\"ok\""))
            assertTrue(searchResult.contains("\"activated_tools\":[]"))
            assertEquals(
                listOf("tool_discovery_tool", "web_search", "web_extract"),
                signatureCache.activeToolNames,
            )
        }

    private fun catalogEntry(
        name: String,
        disclosureMode: ToolDisclosureMode,
    ): ToolCatalogEntry =
        ToolCatalogEntry(
            name = name,
            description = "$name description",
            disclosureMode = disclosureMode,
        )

    private fun createToolContext(requestId: Int = cancellationGate.currentRequestId()): LiteRtToolContext =
        LiteRtToolContext(
            modelType = ModelType.DEFAULT,
            chatId = ChatId("chat-1"),
            userMessageId = MessageId("msg-1"),
            toolLoop = toolLoop,
            toolArgumentsCodecPort = toolArgumentsCodecPort,
            turn =
                LiteRtTurnSnapshot(
                    requestId = requestId,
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

    private fun createSearchChatHistoryToolset(): LiteRtNativeToolsets.LocalSearchChatHistoryToolset =
        LiteRtNativeToolsets.LocalSearchChatHistoryToolset(createToolContext())

    private fun createExtractToolset(): LiteRtNativeToolsets.LocalExtractToolset =
        LiteRtNativeToolsets.LocalExtractToolset(createToolContext())
}
