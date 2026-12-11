@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the OpenAI Java SDK surface (third-party SDK boundary).
package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.application.util.FakeToolStreamGatePort
import com.browntowndev.enclave.core.infrastructure.inference.openai.PreRetrievalContextSidecar
import com.browntowndev.enclave.core.infrastructure.inference.openai.StreamedOpenAiResponse
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.SidecarUserContentEmbedder
import com.openai.client.OpenAIClient
import com.openai.models.chat.completions.ChatCompletionCreateParams
import com.openai.models.chat.completions.ChatCompletionMessageParam
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * PC-XAI live-context scenarios: multi-call tool loops and a new user turn after
 * [resetAppendOnlyForNewPrompt] (same boundary as [RustLoopInferenceService.sendPrompt]).
 *
 * These prove **cache-eligible wire prefix** stability (transcript + stable system + tools[]).
 * They do not assert provider [cacheReadInputTokens] — that requires a live API or usage mocks.
 */
class XaiPromptCacheLiveContextTest {
    private val loggingPort = FakeLoggingPort()

    private val stableTools =
        listOf(
            ToolDefinition.WEB_SEARCH,
            ToolDefinition.APPEND_BLOCKS,
        )

    private val chatOptions =
        GenerationOptions(
            reasoningBudget = 0,
            chatId = ChatId("chat-live-context"),
            activeTools = stableTools,
        )

    @Test
    fun PC_XAI_07_user_turn_tool_loop_then_new_user_turn_preserves_cache_eligible_transcript_prefix() =
        runTest {
            val captured = mutableListOf<ChatCompletionCreateParams>()
            val service = capturingXaiService(captured)
            val fixture = liveToolLoopFixture()

            // ── User turn 1: tool loop (3 model calls, same sendPrompt session) ──
            service.completeSingleTurn(
                sessionMessages = listOf(fixture.userMessage),
                systemPrompt = fixture.systemPrompt,
                contextSidecars = ledgerSidecar(1),
                availableTools = stableTools,
                allowToolCall = true,
                onTextToken = {},
                onThinkingToken = {},
                options = chatOptions,
            )
            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        fixture.userMessage,
                        fixture.assistantWithTool,
                        fixture.toolResult,
                    ),
                systemPrompt = fixture.systemPrompt,
                contextSidecars = ledgerSidecar(2),
                availableTools = stableTools,
                allowToolCall = true,
                onTextToken = {},
                onThinkingToken = {},
                options = chatOptions,
            )
            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        fixture.userMessage,
                        fixture.assistantWithTool,
                        fixture.toolResult,
                        fixture.assistantSummary,
                    ),
                systemPrompt = fixture.systemPrompt,
                contextSidecars = ledgerSidecar(3),
                availableTools = stableTools,
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = chatOptions,
            )
            val turnOneFinal = captured.last()
            val turnOneEligible = turnOneFinal.messagesOrThrow().cacheEligibleWire()
            val turnOneTools = turnOneFinal.tools().get().map { it.asFunction().functionOrThrow().nameOrThrow() }

            // ── New user prompt boundary (RustLoop sendPrompt start) ──
            service.resetAppendOnlyForNewPrompt()

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        fixture.userMessage,
                        fixture.assistantWithTool,
                        fixture.toolResult,
                        fixture.assistantSummary,
                        AgentLoopMessage(id = "u2", role = Role.USER, content = "Follow-up question"),
                    ),
                systemPrompt = fixture.systemPrompt,
                contextSidecars =
                    buildContextSidecars(
                        ledgerTurn = 4,
                        toolIndex = """{"advertised_tools":["web_search","append_blocks"]}""",
                    ),
                availableTools = stableTools,
                allowToolCall = true,
                onTextToken = {},
                onThinkingToken = {},
                options = chatOptions,
            )
            val turnTwoFirst = captured.last()
            val turnTwoEligible = turnTwoFirst.messagesOrThrow().cacheEligibleWire()
            val turnOneWire = turnOneFinal.messagesOrThrow().map { it.asWireText() }
            val turnTwoWireLines = turnTwoFirst.messagesOrThrow().map { it.asWireText() }

            assertEquals(
                listOf("chat-live-context"),
                turnOneFinal._headers().values("x-grok-conv-id"),
                "turn 1 must attach conversation id for xAI cache routing",
            )
            assertEquals(
                listOf("chat-live-context"),
                turnTwoFirst._headers().values("x-grok-conv-id"),
            )
            assertEquals(turnOneTools, turnTwoFirst.tools().get().map { it.asFunction().functionOrThrow().nameOrThrow() })

            assertTrue(
                turnTwoEligible.size > turnOneEligible.size,
                "turn 2 must extend turn 1 transcript",
            )
            val sharedPrefixLength = turnOneEligible.size
            for (index in 0 until sharedPrefixLength) {
                assertEquals(
                    turnOneEligible[index],
                    turnTwoEligible[index],
                    "cache-eligible wire mismatch at transcript index $index " +
                        "(provider prefix cache would miss from this byte)",
                )
            }
            for (index in turnOneWire.indices) {
                assertEquals(
                    turnOneWire[index],
                    turnTwoWireLines[index],
                    "real xAI messages[] prefix mismatch at index $index",
                )
            }

            val turnTwoWire = turnTwoFirst.messagesOrThrow()
            assertTrue(
                turnTwoWire.any { message ->
                    message.isUser() &&
                        message.asUser().contentOrThrow().asText().contains(ledgerSidecar(1))
                },
                "prior sidecars are part of the xAI messages[] prefix and must be replayed",
            )
            assertTrue(
                turnTwoEligible.any { it.contains("Follow-up question") },
            )
            assertTrue(
                turnTwoWire.any { message ->
                    message.isUser() &&
                        message
                            .asUser()
                            .contentOrThrow()
                            .asText()
                            .contains("advertised_tools")
                },
                "current-turn tool index sidecar must be present on the live wire tail",
            )
        }

    @Test
    fun PC_XAI_08_rag_pre_retrieval_sidecar_keeps_cache_eligible_user_bytes_stable() =
        runTest {
            val captured = mutableListOf<ChatCompletionCreateParams>()
            val service = capturingXaiService(captured)
            val stableSystem = "You are a helpful assistant."
            val ragContext = "# RELEVANT WEB SEARCH RESULTS:\nfixture-result"
            val turnOneUser =
                AgentLoopMessage(id = "u1", role = Role.USER, content = "Question needing search?")

            service.completeSingleTurn(
                sessionMessages = listOf(turnOneUser),
                systemPrompt = stableSystem,
                contextSidecars = null,
                availableTools = stableTools,
                allowToolCall = true,
                onTextToken = {},
                onThinkingToken = {},
                options = chatOptions.copy(volatileTurnContext = ragContext),
            )
            val turnOneWire = captured.last().messagesOrThrow()
            val turnOneEligible = turnOneWire.cacheEligibleWire()
            val userText = turnOneWire.first { it.isUser() }.asUser().contentOrThrow().asText()
            assertTrue(userText.startsWith("Question needing search?"))
            assertTrue(userText.contains("[Sidecar-"))
            assertTrue(userText.contains("RELEVANT WEB SEARCH RESULTS"))

            service.resetAppendOnlyForNewPrompt()

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        turnOneUser,
                        AgentLoopMessage(id = "a1", role = Role.ASSISTANT, content = "answer"),
                        AgentLoopMessage(id = "u2", role = Role.USER, content = "Follow-up question"),
                    ),
                systemPrompt = stableSystem,
                contextSidecars = ledgerSidecar(2),
                availableTools = stableTools,
                allowToolCall = true,
                onTextToken = {},
                onThinkingToken = {},
                options = chatOptions,
            )
            val turnTwoEligible = captured.last().messagesOrThrow().cacheEligibleWire()
            assertTrue(turnTwoEligible.size > turnOneEligible.size)
            for (index in turnOneEligible.indices) {
                assertEquals(
                    turnOneEligible[index],
                    turnTwoEligible[index],
                    "cache-eligible transcript must not embed RAG in USER bytes at index $index",
                )
            }
            assertFalse(
                turnTwoEligible.any { it.startsWith("USER:# RELEVANT WEB SEARCH RESULTS") },
            )
        }

    @Test
    fun PC_XAI_09_tool_result_json_unchanged_across_in_turn_model_calls() =
        runTest {
            val captured = mutableListOf<ChatCompletionCreateParams>()
            val service = capturingXaiService(captured)
            val fixture = liveToolLoopFixture()
            val toolResultJson = """{"results":[{"title":"Cat"}]}"""

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        fixture.userMessage,
                        fixture.assistantWithTool,
                        fixture.toolResult,
                    ),
                systemPrompt = fixture.systemPrompt,
                contextSidecars = ledgerSidecar(2),
                availableTools = stableTools,
                allowToolCall = true,
                onTextToken = {},
                onThinkingToken = {},
                options = chatOptions,
            )
            val afterTools = captured.last().messagesOrThrow().first { it.isTool() }

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        fixture.userMessage,
                        fixture.assistantWithTool,
                        fixture.toolResult,
                        fixture.assistantSummary,
                    ),
                systemPrompt = fixture.systemPrompt,
                contextSidecars = ledgerSidecar(3),
                availableTools = stableTools,
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = chatOptions,
            )
            val afterSummary =
                captured
                    .last()
                    .messagesOrThrow()
                    .first { it.isTool() && it.asTool().contentOrThrow().asText() == toolResultJson }

            assertEquals(
                afterTools.asTool().toolCallIdOrThrow(),
                afterSummary.asTool().toolCallIdOrThrow(),
            )
            assertEquals(toolResultJson, afterSummary.asTool().contentOrThrow().asText())
        }

    @Test
    fun PC_XAI_11_pre_tool_request_bytes_are_prefix_of_post_tool_request() =
        runTest {
            val captured = mutableListOf<ChatCompletionCreateParams>()
            val service = capturingXaiService(captured)
            val fixture = liveToolLoopFixture()

            service.completeSingleTurn(
                sessionMessages = listOf(fixture.userMessage),
                systemPrompt = fixture.systemPrompt,
                contextSidecars = ledgerSidecar(1),
                availableTools = stableTools,
                allowToolCall = true,
                onTextToken = {},
                onThinkingToken = {},
                options = chatOptions,
            )
            val preTool = captured.last().messagesOrThrow()

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        fixture.userMessage,
                        fixture.assistantWithTool,
                        fixture.toolResult,
                        fixture.agentBudgetMessage,
                    ),
                systemPrompt = fixture.systemPrompt,
                contextSidecars =
                    buildContextSidecars(
                        ledgerTurn = 2,
                        toolIndex = """{"advertised_tools":["web_search"]}""",
                    ),
                availableTools = stableTools,
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = chatOptions,
            )
            val postTool = captured.last().messagesOrThrow()
            val preToolParams = captured[captured.size - 2]
            val postToolParams = captured.last()

            assertTrue(
                postTool.size > preTool.size,
                "post-tool wire must extend pre-tool wire",
            )
            assertEquals(
                preToolParams.tools().orElse(null),
                postToolParams.tools().orElse(null),
                "tools[] must be byte-stable when toolChoice flips to none",
            )
            for (index in preTool.indices) {
                val preText = preTool[index].asWireText()
                val postText = postTool[index].asWireText()
                if (index == preTool.indices.last) {
                    assertTrue(
                        postText.startsWith(preText),
                        "xAI cache requires request[$index] prefix unchanged after tools; was: $postText, expected prefix: $preText"
                    )
                } else {
                    assertEquals(
                        preText,
                        postText,
                        "xAI cache requires request[$index] bytes unchanged after tools; was invalidated",
                    )
                }
            }
        }

    @Test
    fun PC_XAI_08_in_turn_tool_loop_preserves_cache_eligible_prefix_and_tools_with_ledger() =
        runTest {
            val captured = mutableListOf<ChatCompletionCreateParams>()
            val service = capturingXaiService(captured)
            val fixture = liveToolLoopFixture()

            service.completeSingleTurn(
                sessionMessages = listOf(fixture.userMessage),
                systemPrompt = fixture.systemPrompt,
                contextSidecars = ledgerSidecar(1),
                availableTools = stableTools,
                allowToolCall = true,
                onTextToken = {},
                onThinkingToken = {},
                options = chatOptions,
            )
            val toolsCall1 =
                captured
                    .last()
                    .tools()
                    .get()
                    .map { it.asFunction().functionOrThrow().nameOrThrow() }

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        fixture.userMessage,
                        fixture.assistantWithTool,
                        fixture.toolResult,
                    ),
                systemPrompt = fixture.systemPrompt,
                contextSidecars =
                    buildContextSidecars(
                        ledgerTurn = 2,
                        toolIndex = """{"advertised_tools":["web_search"]}""",
                    ),
                availableTools = stableTools,
                allowToolCall = true,
                onTextToken = {},
                onThinkingToken = {},
                options = chatOptions,
            )
            val call2Eligible = captured.last().messagesOrThrow().cacheEligibleWire()
            val toolsCall2 =
                captured
                    .last()
                    .tools()
                    .get()
                    .map { it.asFunction().functionOrThrow().nameOrThrow() }

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        fixture.userMessage,
                        fixture.assistantWithTool,
                        fixture.toolResult,
                        fixture.assistantSummary,
                    ),
                systemPrompt = fixture.systemPrompt,
                contextSidecars = ledgerSidecar(3),
                availableTools = stableTools,
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = chatOptions,
            )
            val call3Eligible = captured.last().messagesOrThrow().cacheEligibleWire()

            assertEquals(toolsCall1, toolsCall2, "tools[] must be identical across in-turn model calls")
            assertTrue(call3Eligible.size >= call2Eligible.size)
            for (index in call2Eligible.indices) {
                assertEquals(
                    call2Eligible[index],
                    call3Eligible[index],
                    "in-turn cache-eligible prefix must not shift when post-tool assistant is added",
                )
            }
        }

    private data class LiveToolLoopFixture(
        val systemPrompt: String,
        val userMessage: AgentLoopMessage,
        val assistantWithTool: AgentLoopMessage,
        val toolResult: AgentLoopMessage,
        val agentBudgetMessage: AgentLoopMessage,
        val assistantSummary: AgentLoopMessage,
    )

    private fun liveToolLoopFixture(): LiveToolLoopFixture =
        LiveToolLoopFixture(
            systemPrompt = "You are a helpful assistant.",
            userMessage =
                AgentLoopMessage(id = "u1", role = Role.USER, content = "Search for cats"),
            assistantWithTool =
                AgentLoopMessage(
                    id = "a1",
                    role = Role.ASSISTANT,
                    content = "",
                    metadataJson =
                        """
                        {"raw_tool_calls":[{"id":"call_1","name":"web_search","arguments_json":"{\"query\":\"cats\"}"}]}
                        """.trimIndent(),
                ),
            toolResult =
                AgentLoopMessage(
                    id = "t1",
                    role = Role.USER,
                    content = """{"results":[{"title":"Cat"}]}""",
                    metadataJson = """{"call_id":"call_1"}""",
                ),
            agentBudgetMessage =
                AgentLoopMessage(
                    id = "tool-agent-budget-0-0",
                    role = Role.ASSISTANT,
                    content =
                        "<system_context>\nTool budget: 1/35 used (34 remaining). Tools enabled.\n</system_context>",
                    metadataJson = """{"agent_tool_budget":true}""",
                ),
            assistantSummary =
                AgentLoopMessage(id = "a2", role = Role.ASSISTANT, content = "Here are cat results."),
        )

    private fun ledgerSidecar(turn: Int): String = """State ledger JSON: {"turn":$turn}"""

    private fun buildContextSidecars(
        ledgerTurn: Int,
        toolIndex: String? = null,
    ): String =
        buildString {
            appendLine("State ledger JSON: {\"turn\":$ledgerTurn}")
            toolIndex?.let { appendLine("Tool context index JSON: $it") }
        }.trimEnd()

    private fun capturingXaiService(captured: MutableList<ChatCompletionCreateParams>): BaseOpenAiSdkInferenceService =
        object : XaiInferenceServiceImpl(
            client = mockk<OpenAIClient>(),
            modelId = "grok-4.3",
            modelType = ModelType.FAST,
            loggingPort = loggingPort,
            toolStreamGatePort = FakeToolStreamGatePort(),
        ) {
            override val tag: String = "XaiPromptCacheLiveContextTest"

            override suspend fun streamChatCompletions(
                params: ChatCompletionCreateParams,
                chatId: com.browntowndev.enclave.domain.model.chat.ChatId?,
                userMessageId: com.browntowndev.enclave.domain.model.chat.MessageId?,
                assistantMessageId: com.browntowndev.enclave.domain.model.chat.MessageId?,
                emitEvent: suspend (InferenceEvent) -> Unit,
            ): StreamedOpenAiResponse {
                captured.add(params)
                return StreamedOpenAiResponse(
                    emittedAny = true,
                    functionCalls = emptyList(),
                    responseId = "resp_1",
                    providerToolCallIds = emptyList(),
                    providerToolItemIds = emptyList(),
                    assistantMessageText = "ok",
                )
            }
        }

    private fun List<ChatCompletionMessageParam>.cacheEligibleWire(): List<String> =
        map { it.toCacheEligibleWireLineClean() }

    private fun ChatCompletionMessageParam.toCacheEligibleWireLineClean(): String =
        when {
            isSystem() -> "SYSTEM:${asSystem().contentOrThrow().asText()}"
            isUser() -> {
                val cleanText = SidecarUserContentEmbedder.stripSidecarBlocks(asUser().contentOrThrow().asText())
                "USER:$cleanText"
            }
            isAssistant() -> {
                val assistant = asAssistant()
                val tools =
                    if (assistant.toolCalls().isPresent) {
                        assistant.toolCalls().get().joinToString { tc ->
                            tc.asFunction().functionOrThrow().nameOrThrow()
                        }
                    } else {
                        ""
                    }
                val text =
                    if (assistant.content().isPresent && assistant.content().get().isText()) {
                        assistant.content().get().asText()
                    } else {
                        ""
                    }
                "ASSISTANT:text=$text;tools=$tools"
            }
            isTool() -> "TOOL:${asTool().toolCallIdOrThrow()}:${asTool().contentOrThrow().asText()}"
            else -> toString()
        }

    private fun ChatCompletionMessageParam.isVolatileSidecar(): Boolean {
        if (!isSystem()) return false
        val text = asSystem().contentOrThrow().asText()
        return PreRetrievalContextSidecar.isSidecarText(text) ||
            text.startsWith("State ledger JSON:") ||
            text.startsWith("Tool context index JSON:") ||
            text.startsWith("File context index JSON:")
    }

    private fun ChatCompletionMessageParam.isStableSessionSystemMessage(): Boolean =
        isSystem() && !isVolatileSidecar()

    @Test
    @DisplayName("SC-VOL-01 prefix set after format cleanup")
    fun SC_VOL_01_volatileSidecarDetectionAlignment() {
        fun systemMessage(text: String): ChatCompletionMessageParam =
            ChatCompletionMessageParam.ofSystem(
                com.openai.models.chat.completions.ChatCompletionSystemMessageParam
                    .builder()
                    .content(text)
                    .build(),
            )

        assertTrue(systemMessage("""State ledger JSON: {"k":1}""").isVolatileSidecar())
        assertFalse(systemMessage("Context management sidecars:").isVolatileSidecar())
        assertFalse(systemMessage("Cache hints: breakpoint:system").isVolatileSidecar())
    }

    @Test
    @DisplayName("SC-VOL-02 pre-retrieval sidecar")
    fun SC_VOL_02_preRetrievalVolatileDetectionUnchanged() {
        val text = "${PreRetrievalContextSidecar.MARKER}\nmemory hits"
        val message =
            ChatCompletionMessageParam.ofSystem(
                com.openai.models.chat.completions.ChatCompletionSystemMessageParam
                    .builder()
                    .content(text)
                    .build(),
            )

        assertTrue(message.isVolatileSidecar())
        assertFalse(message.isStableSessionSystemMessage())
    }

    @Test
    @DisplayName("SC-FMT-MUT sidecar string forbidden patterns")
    fun SC_FMT_MUT_xaiDuplicateBuilderForbiddenPatterns() {
        val side =
            buildContextSidecars(
                ledgerTurn = 1,
                toolIndex = """{"advertised_tools":["web_search"]}""",
            )
        assertSidecarWireFormatCompliant(side)
    }

    private fun assertSidecarWireFormatCompliant(side: String?) {
        if (side == null) return
        assertFalse(side.contains("Context management sidecars:"))
        assertFalse(side.contains("Cache hints:"))
        assertFalse(Regex("""\|(fresh|stale)\|""").containsMatchIn(side))
        assertFalse(Regex("""\[(TOOL_OUTPUT|FILE_OUTLINE)\|turn:""").containsMatchIn(side))
    }

    private fun ChatCompletionMessageParam.toCacheEligibleWireLine(): String =
        when {
            isSystem() -> "SYSTEM:${asSystem().contentOrThrow().asText()}"
            isUser() -> "USER:${asUser().contentOrThrow().asText()}"
            isAssistant() -> {
                val assistant = asAssistant()
                val tools =
                    if (assistant.toolCalls().isPresent) {
                        assistant.toolCalls().get().joinToString { tc ->
                            tc.asFunction().functionOrThrow().nameOrThrow()
                        }
                    } else {
                        ""
                    }
                val text =
                    if (assistant.content().isPresent && assistant.content().get().isText()) {
                        assistant.content().get().asText()
                    } else {
                        ""
                    }
                "ASSISTANT:text=$text;tools=$tools"
            }
            isTool() -> "TOOL:${asTool().toolCallIdOrThrow()}:${asTool().contentOrThrow().asText()}"
            else -> toString()
        }

    private fun ChatCompletionMessageParam.asWireText(): String =
        when {
            isSystem() -> "SYSTEM:${asSystem().contentOrThrow().asText()}"
            isUser() -> "USER:${asUser().contentOrThrow().asText()}"
            isAssistant() -> "ASSISTANT:${asAssistant().toolCalls().isPresent}"
            isTool() -> "TOOL:${asTool().toolCallIdOrThrow()}:${asTool().contentOrThrow().asText()}"
            else -> toString()
        }
}
