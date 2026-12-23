@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the OpenAI Java SDK surface (third-party SDK boundary).
package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentLoopToolCallFormat
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.InferenceNetworkException
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolStreamGateFinish
import com.browntowndev.enclave.domain.model.inference.ToolStreamGateHandle
import com.browntowndev.enclave.domain.model.inference.ToolStreamGatePushResult
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.application.util.FakeToolStreamGatePort
import com.browntowndev.enclave.core.infrastructure.inference.openai.StreamedOpenAiResponse
import com.openai.client.OpenAIClient
import com.openai.core.JsonValue
import com.openai.errors.BadRequestException
import com.openai.models.chat.completions.ChatCompletionCreateParams
import com.openai.models.responses.ResponseCreateParams
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertFalse

/**
 * Tests for [BaseOpenAiSdkInferenceService] focusing on:
 * - describeException edge cases
 * - mergeSystemPrompt behavior
 * - completeSingleTurn provider-message mapping
 */
class BaseOpenAiSdkInferenceServiceTest {
    private val loggingPort = FakeLoggingPort()
    private val client = mockk<OpenAIClient>()

    // ── describeException ──────────────────────────────────────────────────────

    @Test
    fun `describeException ignores malformed optional error fields`() {
        val service = createService()
        val exception = mockk<BadRequestException>()
        every { exception.message } returns "400 Bad Request"
        every { exception.statusCode() } returns 400
        every { exception.code() } throws IllegalStateException("code field malformed")
        every { exception.type() } returns java.util.Optional.of("invalid_request_error")
        every { exception.param() } returns java.util.Optional.of("model")
        every { exception.body() } returns JsonValue.from(mapOf("error" to mapOf("message" to "bad request")))

        val description = service.describe(exception)

        assertFalse(description.contains("code="))
        assertFalse(description.contains("IllegalStateException"))
        assertTrue(
            loggingPort.warningCalls.any {
                it.first == "BaseOpenAiSdkInferenceServiceTest" &&
                    it.second.contains("Skipping malformed API error field")
            },
        )
    }

    @Test
    fun `describeException includes status code and body for OpenAIServiceException`() {
        val service = createService()
        val exception = mockk<BadRequestException>()
        every { exception.message } returns "400 Bad Request"
        every { exception.statusCode() } returns 400
        every { exception.code() } returns java.util.Optional.of("invalid_request")
        every { exception.type() } returns java.util.Optional.of("invalid_request_error")
        every { exception.param() } returns java.util.Optional.of("model")
        every { exception.body() } returns JsonValue.from(mapOf("error" to mapOf("message" to "bad request")))

        val description = service.describe(exception)

        assertTrue(description.contains("exception=BadRequestException"))
        assertTrue(description.contains("message=400 Bad Request"))
        assertTrue(description.contains("status=400"))
        assertTrue(description.contains("code=invalid_request"))
    }

    @Test
    fun `describeException handles non-OpenAI exceptions`() {
        val service = createService()
        val exception = RuntimeException("Connection timeout")

        val description = service.describe(exception)

        assertTrue(description.contains("exception=RuntimeException"))
        assertTrue(description.contains("message=Connection timeout"))
        assertFalse(description.contains("status="))
    }

    // ── completeSingleTurn / toOpenAiChatParam ────────────────────────────────

    @Test
    fun `toOpenAiChatParam maps compact-summary id to system message`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse(""),
                )

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(
                            id = "compact-summary-abc",
                            role = Role.ASSISTANT,
                            content = "Prior summary",
                            metadataJson = "null",
                        ),
                    ),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0),
            )

            val messages = capturedParams!!.messagesOrThrow()
            assertEquals(1, messages.size)
            assertTrue(messages[0].isSystem())
            assertTrue(
                messages[0]
                    .asSystem()
                    .contentOrThrow()
                    .asText()
                    .contains("[Conversation summary]"),
            )
            assertTrue(
                messages[0]
                    .asSystem()
                    .contentOrThrow()
                    .asText()
                    .contains("Prior summary"),
            )
        }

    @Test
    fun `toOpenAiChatParam maps call_id metadata to tool message after matching assistant tool call`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val rawToolCallsMetadata =
                """
                {"raw_tool_calls":[{"id":"call_xyz","name":"web_search","arguments_json":"{\"q\":\"test\"}"}]}
                """.trimIndent()
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse(""),
                )

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(
                            id = "assistant-tool-call",
                            role = Role.ASSISTANT,
                            content = "",
                            metadataJson = rawToolCallsMetadata,
                        ),
                        AgentLoopMessage(
                            id = "tool-result-1",
                            role = Role.ASSISTANT,
                            content = """{"result": "ok"}""",
                            metadataJson = """{"call_id": "call_xyz"}""",
                        ),
                    ),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0),
            )

            val messages = capturedParams!!.messagesOrThrow()
            assertEquals(2, messages.size)
            assertTrue(messages[0].isAssistant())
            assertTrue(messages[1].isTool())
            assertEquals("call_xyz", messages[1].asTool().toolCallIdOrThrow())
        }

    @Test
    fun etr_k_01_complete_single_turn_maps_canonical_raw_tool_calls_to_sdk() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse(""),
                )

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(
                            id = "assistant-etr-01",
                            role = Role.ASSISTANT,
                            content = "I'll search.",
                            metadataJson =
                                """{"raw_tool_calls":[{"id":"call_1","name":"web_search","arguments_json":"{\"query\":\"rust\"}"}]}""",
                        ),
                    ),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0),
            )

            val messages = capturedParams!!.messagesOrThrow()
            assertEquals(1, messages.size)
            assertTrue(messages[0].isAssistant())
            val toolCalls = messages[0].asAssistant().toolCalls()
            assertTrue(toolCalls.isPresent)
            assertEquals(1, toolCalls.get().size)
            val functionCall = toolCalls.get()[0].asFunction()
            assertEquals("web_search", functionCall.functionOrThrow().nameOrThrow())
            assertEquals("call_1", functionCall.idOrThrow())
            assertEquals("""{"query":"rust"}""", functionCall.functionOrThrow().argumentsOrThrow())
        }

    @Test
    fun etr_k_02_complete_single_turn_replays_arguments_json_verbatim() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse(""),
                )
            val expectedArgs = """{"artifactId":"art-1","blocks":[],"isComplete":false}"""

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(
                            id = "assistant-etr-02",
                            role = Role.ASSISTANT,
                            content = "",
                            metadataJson =
                                """{"raw_tool_calls":[{"id":"call_ab","name":"append_blocks","arguments_json":"{\"artifactId\":\"art-1\",\"blocks\":[],\"isComplete\":false}"}]}""",
                        ),
                    ),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0),
            )

            val functionCall =
                capturedParams!!
                    .messagesOrThrow()[0]
                    .asAssistant()
                    .toolCalls()
                    .get()[0]
                    .asFunction()
            assertEquals(expectedArgs, functionCall.functionOrThrow().argumentsOrThrow())
        }

    @Test
    fun `toOpenAiChatParam maps raw_tool_calls metadata to assistant message with tool calls`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val rawToolCallsMetadata =
                """
                {"raw_tool_calls":[{"id":"call_1","name":"web_search","arguments_json":"{\"q\":\"test\"}"}]}
                """.trimIndent()
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse(""),
                )

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(
                            id = "assistant-1",
                            role = Role.ASSISTANT,
                            content = "I'll search.",
                            metadataJson = rawToolCallsMetadata,
                        ),
                    ),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0),
            )

            val messages = capturedParams!!.messagesOrThrow()
            assertEquals(1, messages.size)
            assertTrue(messages[0].isAssistant())
            val toolCalls = messages[0].asAssistant().toolCalls()
            assertTrue(toolCalls.isPresent)
            assertEquals(1, toolCalls.get().size)
            val functionCall = toolCalls.get()[0].asFunction()
            assertEquals("web_search", functionCall.functionOrThrow().nameOrThrow())
            assertEquals("call_1", functionCall.idOrThrow())
        }

    @Test
    fun `toOpenAiChatParam replays provider reasoning content on assistant tool call`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val metadata =
                """
                {
                  "provider_reasoning":{"reasoning_content":"need tool output first"},
                  "raw_tool_calls":[{"id":"call_1","name":"web_search","arguments_json":"{\"q\":\"test\"}"}]
                }
                """.trimIndent()
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse(""),
                )

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(
                            id = "assistant-1",
                            role = Role.ASSISTANT,
                            content = "",
                            metadataJson = metadata,
                        ),
                    ),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options =
                    GenerationOptions(
                        reasoningBudget = 0,
                        includeReasoningContentOnRequest = true,
                    ),
            )

            val assistant = requireNotNull(capturedParams).messagesOrThrow()[0].asAssistant()
            val reasoning =
                assistant
                    ._allProperties()["reasoning_content"]
                    ?.convert(String::class.java)
            assertEquals("need tool output first", reasoning)
        }

    @Test
    fun `toOpenAiChatParam maps plain assistant to assistant message without tool calls`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse(""),
                )

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(
                            id = "assistant-plain",
                            role = Role.ASSISTANT,
                            content = "Plain response",
                            metadataJson = "null",
                        ),
                    ),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0),
            )

            val messages = capturedParams!!.messagesOrThrow()
            assertEquals(1, messages.size)
            assertTrue(messages[0].isAssistant())
            assertFalse(messages[0].asAssistant().toolCalls().isPresent)
        }

    @Test
    fun `completeSingleTurn returns Stop finish reason for text-only response`() =
        runTest {
            val service =
                createSingleTurnService(
                    response = emptyTextResponse("Hello there"),
                )

            val result =
                service.completeSingleTurn(
                    sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "hi", metadataJson = "null")),
                    systemPrompt = "",
                    availableTools = emptyList(),
                    allowToolCall = false,
                    onTextToken = {},
                    onThinkingToken = {},
                    options = GenerationOptions(reasoningBudget = 0),
                )

            assertEquals(AgentFinishReason.Stop, result.finishReason)
            assertEquals("Hello there", result.assistantText)
            assertTrue(result.toolCalls.isEmpty())
        }

    @Test
    fun `completeSingleTurn returns ToolUse finish reason for tool call response`() =
        runTest {
            val service =
                createSingleTurnService(
                    response =
                        StreamedOpenAiResponse(
                            emittedAny = true,
                            functionCalls =
                                listOf(
                                    ToolCallRequest(
                                        toolName = "web_search",
                                        argumentsJson = """{"q":"test"}""",
                                        provider = "TEST",
                                        modelType = ModelType.FAST,
                                    ),
                                ),
                            responseId = "resp_1",
                            providerToolCallIds = listOf("call_abc"),
                            providerToolItemIds = listOf("item_abc"),
                            assistantMessageText = "",
                        ),
                )

            val result =
                service.completeSingleTurn(
                    sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "search", metadataJson = "null")),
                    systemPrompt = "",
                    availableTools = emptyList(),
                    allowToolCall = true,
                    onTextToken = {},
                    onThinkingToken = {},
                    options = GenerationOptions(reasoningBudget = 0),
                )

            assertEquals(AgentFinishReason.ToolUse, result.finishReason)
            assertEquals(1, result.toolCalls.size)
            assertEquals("web_search", result.toolCalls[0].name)
            assertEquals("call_abc", result.toolCalls[0].id)
            assertEquals(null, result.assistantText)
        }

    @Test
    fun `completeSingleTurn carries provider reasoning content from streamed response`() =
        runTest {
            val service =
                createSingleTurnService(
                    response =
                        StreamedOpenAiResponse(
                            emittedAny = true,
                            functionCalls =
                                listOf(
                                    ToolCallRequest(
                                        toolName = "web_search",
                                        argumentsJson = """{"q":"test"}""",
                                        provider = "TEST",
                                        modelType = ModelType.FAST,
                                    ),
                                ),
                            responseId = "resp_1",
                            providerToolCallIds = listOf("call_abc"),
                            providerToolItemIds = listOf("item_abc"),
                            assistantMessageText = "",
                            providerReasoningContent = "need tool output first",
                        ),
                )

            val result =
                service.completeSingleTurn(
                    sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "search", metadataJson = "null")),
                    systemPrompt = "",
                    availableTools = emptyList(),
                    allowToolCall = true,
                    onTextToken = {},
                    onThinkingToken = {},
                    options = GenerationOptions(reasoningBudget = 0),
                )

            assertEquals("need tool output first", result.providerReasoningContent)
        }

    @Test
    fun cl_k_04_base_open_ai_does_not_call_tool_stream_gate_port_push() =
        runTest {
            val recordingGate = RecordingToolStreamGatePort()
            val service =
                createSingleTurnService(
                    response =
                        StreamedOpenAiResponse(
                            emittedAny = true,
                            functionCalls = emptyList(),
                            responseId = "resp_stub",
                            providerToolCallIds = emptyList(),
                            providerToolItemIds = emptyList(),
                            assistantMessageText = "ABC",
                        ),
                    toolStreamGatePort = recordingGate,
                )
            val tokens = StringBuilder()
            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(id = "u1", role = Role.USER, content = "hi", metadataJson = "null"),
                    ),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = true,
                onTextToken = { tokens.append(it) },
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0),
            )
            assertEquals(0, recordingGate.pushCalls.size, "CL-K-04 pushCalls")
            assertEquals("ABC", tokens.toString(), "CL-K-04 onTextToken")
        }

    @Test
    fun `completeSingleTurn submits leaked DSML raw without Kotlin tool reification`() =
        runTest {
            val leakedText =
                """
                < | DSML | tool_calls>< | DSML | invoke name="web_search">
                < | DSML | parameter name="query" string="true">digg.com xAI completes training Grok V9</ | DSML | parameter>
                </ | DSML | invoke></ | DSML | tool_calls>
                """.trimIndent()
            val service =
                createSingleTurnService(
                    response = emptyTextResponse(leakedText),
                )

            val result =
                service.completeSingleTurn(
                    sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "search", metadataJson = "null")),
                    systemPrompt = "",
                    availableTools = listOf(ToolDefinition.WEB_SEARCH),
                    allowToolCall = true,
                    onTextToken = {},
                    onThinkingToken = {},
                    options = GenerationOptions(reasoningBudget = 0),
                )

            assertEquals(AgentFinishReason.Stop, result.finishReason)
            assertEquals(leakedText, result.assistantText)
            assertTrue(result.toolCalls.isEmpty())
        }

    @Test
    fun `completeSingleTurn routes xAI multi-agent through Responses API only`() =
        runTest {
            var capturedParams: ResponseCreateParams? = null
            val service =
                createSingleTurnService(
                    provider = "XAI",
                    modelId = "grok-4.20-multi-agent",
                    onResponseParams = { capturedParams = it },
                    responseFailure = null,
                    response = emptyTextResponse("ok"),
                )

            service.completeSingleTurn(
                sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "hi", metadataJson = "null")),
                systemPrompt = "",
                availableTools = listOf(ToolDefinition.WEB_SEARCH),
                allowToolCall = true,
                onTextToken = {},
                onThinkingToken = {},
                options =
                    GenerationOptions(
                        reasoningBudget = 0,
                        apiProvider = ApiProvider.XAI,
                        modelId = "grok-4.20-multi-agent",
                        reasoningEffort = ApiReasoningEffort.HIGH,
                        temperature = 0.7f,
                        topP = 0.9f,
                        maxTokens = 4_096,
                    ),
            )

            val params = requireNotNull(capturedParams)
            assertTrue(params.reasoning().isPresent)
            assertTrue(params.temperature().isPresent)
            assertTrue(params.topP().isPresent)
            assertFalse(params.maxOutputTokens().isPresent)
            assertFalse(params.parallelToolCalls().isPresent)
        }

    @Test
    fun `SCN-HOOK-001 OpenAI retains max_completion_tokens`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    provider = "OPENAI",
                    modelId = "gpt-4o",
                    onParams = { capturedParams = it },
                    response = emptyTextResponse("ok"),
                )

            service.completeSingleTurn(
                sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "hi", metadataJson = "null")),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options =
                    GenerationOptions(
                        reasoningBudget = 0,
                        apiProvider = ApiProvider.OPENAI,
                        modelId = "gpt-4o",
                        maxTokens = 1024,
                    ),
            )

            val params = requireNotNull(capturedParams)
            assertTrue(params.maxCompletionTokens().isPresent)
            assertEquals(1024L, params.maxCompletionTokens().get())
            assertNull(params._additionalBodyProperties()["max_tokens"])
        }

    @Test
    fun `SCN-HOOK-002 ZAI sampling rounds to two decimals`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    provider = "ZAI",
                    modelId = "glm-4.6",
                    onParams = { capturedParams = it },
                    response = emptyTextResponse("ok"),
                    responseFailure = null,
                    zaiSampling = true,
                )

            service.completeSingleTurn(
                sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "hi", metadataJson = "null")),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options =
                    GenerationOptions(
                        reasoningBudget = 0,
                        apiProvider = ApiProvider.ZAI,
                        modelId = "glm-4.6",
                        temperature = 0.123456f,
                    ),
            )

            assertEquals(0.12, requireNotNull(capturedParams).temperature().get())
        }

    @Test
    fun `SCN-REGRESSION-001 OpenAI with tools still sets tool_choice`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    provider = "OPENAI",
                    modelId = "gpt-4o",
                    onParams = { capturedParams = it },
                    response = emptyTextResponse("ok"),
                )

            service.completeSingleTurn(
                sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "hi", metadataJson = "null")),
                systemPrompt = "",
                availableTools = listOf(ToolDefinition.WEB_SEARCH),
                allowToolCall = true,
                onTextToken = {},
                onThinkingToken = {},
                options =
                    GenerationOptions(
                        reasoningBudget = 0,
                        apiProvider = ApiProvider.OPENAI,
                        modelId = "gpt-4o",
                    ),
            )

            val params = requireNotNull(capturedParams)
            assertTrue(params.toolChoice().isPresent)
            assertFalse(
                params.toolChoice().get().isAuto() &&
                    params.toolChoice().get().asAuto() == com.openai.models.chat.completions.ChatCompletionToolChoiceOption.Auto.NONE,
            )
        }

    @Test
    fun `completeSingleTurn rounds ZAI sampling parameters to two decimals`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    provider = "ZAI",
                    modelId = "glm-4.6",
                    onParams = { capturedParams = it },
                    response = emptyTextResponse("ok"),
                    responseFailure = null,
                    zaiSampling = true,
                )

            service.completeSingleTurn(
                sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "hi", metadataJson = "null")),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options =
                    GenerationOptions(
                        reasoningBudget = 0,
                        apiProvider = ApiProvider.ZAI,
                        modelId = "glm-4.6",
                        temperature = 0.7f,
                        topP = 0.95f,
                        maxTokens = 4_096,
                    ),
            )

            val params = requireNotNull(capturedParams)
            assertTrue(params.temperature().isPresent)
            assertTrue(params.topP().isPresent)
            assertEquals(0.7, params.temperature().get())
            assertEquals(0.95, params.topP().get())
        }

    @Test
    fun `completeSingleTurn omits unsupported OpenAI reasoning model sampling parameters`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    provider = "OPENAI",
                    modelId = "o3-mini",
                    onParams = { capturedParams = it },
                    response = emptyTextResponse("ok"),
                )

            service.completeSingleTurn(
                sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "hi", metadataJson = "null")),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options =
                    GenerationOptions(
                        reasoningBudget = 0,
                        apiProvider = ApiProvider.OPENAI,
                        modelId = "o3-mini",
                        reasoningEffort = ApiReasoningEffort.HIGH,
                        temperature = 0.7f,
                        topP = 0.9f,
                        maxTokens = 1_024,
                    ),
            )

            val params = requireNotNull(capturedParams)
            assertTrue(params.reasoningEffort().isPresent)
            assertFalse(params.temperature().isPresent)
            assertFalse(params.topP().isPresent)
            assertTrue(params.maxCompletionTokens().isPresent)
            assertEquals(1_024L, params.maxCompletionTokens().get())
        }

    @Test
    fun `toOpenAiChatParam preserves tool message order after assistant tool calls`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse(""),
                )

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(
                            id = "assistant-1",
                            role = Role.ASSISTANT,
                            content = "",
                            metadataJson =
                                """
                                {"raw_tool_calls":[
                                  {"id":"call_reject","name":"web_search","arguments_json":"{}"},
                                  {"id":"call_ok","name":"web_search","arguments_json":"{\"q\":\"x\"}"}
                                ]}
                                """.trimIndent(),
                        ),
                        AgentLoopMessage(
                            id = "tool-reject",
                            role = Role.ASSISTANT,
                            content = """{"error":"bad args"}""",
                            metadataJson = """{"call_id":"call_reject"}""",
                        ),
                        AgentLoopMessage(
                            id = "tool-ok",
                            role = Role.ASSISTANT,
                            content = """{"results":[]}""",
                            metadataJson = """{"call_id":"call_ok"}""",
                        ),
                    ),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0),
            )

            val messages = requireNotNull(capturedParams).messagesOrThrow()
            assertEquals(3, messages.size)
            assertTrue(messages[0].isAssistant())
            assertTrue(messages[1].isTool())
            assertEquals("call_reject", messages[1].asTool().toolCallIdOrThrow())
            assertTrue(messages[2].isTool())
            assertEquals("call_ok", messages[2].asTool().toolCallIdOrThrow())
        }

    @Test
    fun `toOpenAiChatParam maps agent tool budget sidecar to system message`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse(""),
                )

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(
                            id = "assistant-1",
                            role = Role.ASSISTANT,
                            content = "",
                            metadataJson =
                                """{"raw_tool_calls":[{"id":"call_ok","name":"web_search","arguments_json":"{}"}]}""",
                        ),
                        AgentLoopMessage(
                            id = "tool-ok",
                            role = Role.ASSISTANT,
                            content = """{"results":[]}""",
                            metadataJson = """{"call_id":"call_ok"}""",
                        ),
                        AgentLoopMessage(
                            id = "budget",
                            role = Role.ASSISTANT,
                            content =
                                "<system_context>\nTool budget: 3/50 used (47 remaining). Tools enabled.\n</system_context>",
                            metadataJson = """{"agent_tool_budget":true}""",
                        ),
                    ),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0),
            )

            val messages = requireNotNull(capturedParams).messagesOrThrow()
            assertEquals(3, messages.size)
            assertTrue(messages[0].isAssistant())
            assertTrue(messages[1].isTool())
            assertTrue(messages[2].isSystem())
            val budgetWireText =
                messages[2]
                    .asSystem()
                    .contentOrThrow()
                    .asText()
            assertTrue(budgetWireText.contains("<system_context>"))
            assertTrue(budgetWireText.contains("Tool budget: 3/50 used (47 remaining). Tools enabled."))
            assertEquals(false, budgetWireText.contains("[Agent]"))
            assertEquals(false, budgetWireText.contains(""""_agent""""))
        }

    @Test
    fun `completeSingleTurn converts orphan tool result to user message`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse("ok"),
                )

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(
                            id = "tool-call_1",
                            role = Role.ASSISTANT,
                            content = """{"result":"ok"}""",
                            metadataJson = """{"call_id":"call_1"}""",
                        ),
                    ),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0),
            )

            val messages = requireNotNull(capturedParams).messagesOrThrow()
            assertEquals(1, messages.size)
            assertTrue(messages[0].isUser())
            assertTrue(
                messages[0]
                    .asUser()
                    .contentOrThrow()
                    .asText()
                    .contains("[Tool result]"),
            )
        }

    @Test
    fun `completeSingleTurn skips empty assistant with no valid tool call ids`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse("ok"),
                )

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(
                            id = "assistant-empty-tool",
                            role = Role.ASSISTANT,
                            content = "",
                            metadataJson =
                                """
                                {"raw_tool_calls":[{"id":"","name":"web_search","arguments_json":"{\"q\":\"test\"}"}]}
                                """.trimIndent(),
                        ),
                        AgentLoopMessage(id = "u1", role = Role.USER, content = "continue", metadataJson = "null"),
                    ),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0),
            )

            val messages = requireNotNull(capturedParams).messagesOrThrow()
            assertEquals(1, messages.size)
            assertTrue(messages[0].isUser())
            assertEquals("continue", messages[0].asUser().contentOrThrow().asText())
        }

    @Test
    fun `openAiChatDeltaReasoningText reads OpenRouter reasoning field`() {
        val reasoningText =
            openAiChatDeltaReasoningText(
                mapOf("reasoning" to JsonValue.from("deepseek thought")),
            )

        assertEquals("deepseek thought", reasoningText)
    }

    @Test
    fun `openAiChatDeltaReasoningText reads OpenRouter reasoning details`() {
        val reasoningText =
            openAiChatDeltaReasoningText(
                mapOf(
                    "reasoning_details" to
                        JsonValue.from(
                            listOf(
                                mapOf(
                                    "type" to "reasoning.summary",
                                    "summary" to "summary thought",
                                ),
                                mapOf(
                                    "type" to "reasoning.text",
                                    "text" to "raw thought",
                                ),
                            ),
                        ),
                ),
            )

        assertEquals("summary thoughtraw thought", reasoningText)
    }

    // ── System prompt prepend ────────────────────────────────────────────────────

    @Test
    fun `completeSingleTurn prepends system message when systemPrompt is non-blank and no system in sessionMessages`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse("ok"),
                )

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(id = "u1", role = Role.USER, content = "hello", metadataJson = "null"),
                    ),
                systemPrompt = "You are a helpful assistant.",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0),
            )

            val messages = requireNotNull(capturedParams).messagesOrThrow()
            assertTrue(messages[0].isSystem())
            assertEquals("You are a helpful assistant.", messages[0].asSystem().contentOrThrow().asText())
            assertEquals(2, messages.size)
        }

    @Test
    fun `completeSingleTurn does not double-prepend system message when sessionMessages already has a system message`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse("ok"),
                )

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(
                            id = "sys1",
                            role = Role.SYSTEM,
                            content = "Existing system message",
                            metadataJson = "null",
                        ),
                        AgentLoopMessage(id = "u1", role = Role.USER, content = "hello", metadataJson = "null"),
                    ),
                systemPrompt = "You are a helpful assistant.",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0),
            )

            val messages = requireNotNull(capturedParams).messagesOrThrow()
            val systemMessages = messages.filter { it.isSystem() }
            assertEquals(1, systemMessages.size, "Should not double-prepend system message")
            assertEquals("Existing system message", systemMessages[0].asSystem().contentOrThrow().asText())
        }

    @Test
    fun `completeSingleTurn does not double-prepend system message when existing system message uses cache-control parts`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse("ok"),
                    explicitCacheControl = true,
                )

            service.completeSingleTurn(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(
                            id = "sys1",
                            role = Role.SYSTEM,
                            content = "Existing system message",
                            metadataJson = "null",
                        ),
                        AgentLoopMessage(id = "u1", role = Role.USER, content = "hello", metadataJson = "null"),
                    ),
                systemPrompt = "You are a helpful assistant.",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0),
            )

            val messages = requireNotNull(capturedParams).messagesOrThrow()
            val systemMessages = messages.filter { it.isSystem() }
            assertEquals(1, systemMessages.size, "Should not double-prepend system message")
            val content = systemMessages[0].asSystem().contentOrThrow()
            assertTrue(content.isArrayOfContentParts(), "Cache-controlled system message should use parts content")
            assertEquals(
                "Existing system message",
                content.asArrayOfContentParts().joinToString("") { it.textOrThrow() },
            )
        }

    // ── Image attachment ─────────────────────────────────────────────────────────

    @Test
    fun `completeSingleTurn attaches images to last non-tool-result USER message`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse("ok"),
                )
            val imageFile = createTempPngFile()

            try {
                service.completeSingleTurn(
                    sessionMessages =
                        listOf(
                            AgentLoopMessage(id = "u1", role = Role.USER, content = "what is this?", metadataJson = "null"),
                        ),
                    systemPrompt = "",
                    availableTools = emptyList(),
                    allowToolCall = false,
                    onTextToken = {},
                    onThinkingToken = {},
                    options = GenerationOptions(reasoningBudget = 0, imageUris = listOf(imageFile.toURI().toString())),
                )

                val messages = requireNotNull(capturedParams).messagesOrThrow()
                val userMsg = messages.first { it.isUser() }
                val contentParts = userMsg.asUser().contentOrThrow().asArrayOfContentParts()
                assertTrue(contentParts.any { it.isText() }, "Should have text part")
                assertTrue(contentParts.any { it.isImageUrl() }, "Should have image_url part")
                val textPart = contentParts.first { it.isText() }
                assertEquals("what is this?", textPart.asText().textOrThrow())
            } finally {
                imageFile.delete()
            }
        }

    @Test
    fun `completeSingleTurn does NOT attach images to tool-result messages`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse("ok"),
                )
            val imageFile = createTempPngFile()

            try {
                service.completeSingleTurn(
                    sessionMessages =
                        listOf(
                            AgentLoopMessage(id = "u1", role = Role.USER, content = "search for me", metadataJson = "null"),
                            AgentLoopMessage(
                                id = "a1",
                                role = Role.ASSISTANT,
                                content = "",
                                metadataJson =
                                    """{"raw_tool_calls":[{"id":"call_1","name":"web_search","arguments_json":"{\"q\":\"test\"}"}]}""",
                            ),
                            AgentLoopMessage(
                                id = "tr1",
                                role = Role.ASSISTANT,
                                content = """{"result":"found"}""",
                                metadataJson = """{"call_id":"call_1"}""",
                            ),
                        ),
                    systemPrompt = "",
                    availableTools = emptyList(),
                    allowToolCall = false,
                    onTextToken = {},
                    onThinkingToken = {},
                    options = GenerationOptions(reasoningBudget = 0, imageUris = listOf(imageFile.toURI().toString())),
                )

                val messages = requireNotNull(capturedParams).messagesOrThrow()
                val toolMsg = messages.first { it.isTool() }
                assertTrue(toolMsg.isTool(), "Tool result must remain a tool message")
                val userMsg = messages.first { it.isUser() }
                val content = userMsg.asUser().contentOrThrow()
                assertTrue(content.asArrayOfContentParts().any { it.isImageUrl() }, "Image should be on the USER message")
            } finally {
                imageFile.delete()
            }
        }

    @Test
    fun `completeSingleTurn enables streaming usage in stream options`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse(),
                )

            service.completeSingleTurn(
                sessionMessages = emptyList(),
                systemPrompt = "",
                availableTools = emptyList(),
                allowToolCall = false,
                onTextToken = {},
                onThinkingToken = {},
                options = GenerationOptions(reasoningBudget = 0),
            )

            val streamOptions = requireNotNull(capturedParams).streamOptions()
            assertTrue(streamOptions.isPresent)
            assertEquals(true, streamOptions.get().includeUsage().orElse(false))
        }

    @Test
    fun `completeSingleTurn uses Responses API before Chat Completions for xai`() =
        runTest {
            var responseParams: ResponseCreateParams? = null
            var chatCalled = false
            val service =
                createSingleTurnService(
                    provider = "XAI",
                    modelId = "grok-4.3",
                    response = emptyTextResponse("ok"),
                    responseFailure = null,
                    onResponseParams = { responseParams = it },
                    onParams = { chatCalled = true },
                )

            val result =
                service.completeSingleTurn(
                    sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "hi")),
                    systemPrompt = "system",
                    availableTools = emptyList(),
                    allowToolCall = false,
                    onTextToken = {},
                    onThinkingToken = {},
                    options =
                        GenerationOptions(
                            reasoningBudget = 0,
                            apiProvider = ApiProvider.XAI,
                            modelId = "grok-4.3",
                            chatId = ChatId("chat-123"),
                        ),
                )

            assertEquals("ok", result.assistantText)
            assertFalse(chatCalled)
            assertEquals(listOf("chat-123"), responseParams!!._headers().values("x-grok-conv-id"))
        }

    @Test
    fun `completeSingleTurn falls back to Chat Completions when Responses API fails for eligible xai model`() =
        runTest {
            var responseCalled = false
            var chatCalled = false
            val service =
                createSingleTurnService(
                    provider = "XAI",
                    modelId = "grok-4.3",
                    response = emptyTextResponse("fallback ok"),
                    responseFailure = RuntimeException("responses unavailable"),
                    onResponseParams = { responseCalled = true },
                    onParams = { chatCalled = true },
                )

            val result =
                service.completeSingleTurn(
                    sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "hi")),
                    systemPrompt = "system",
                    availableTools = emptyList(),
                    allowToolCall = false,
                    onTextToken = {},
                    onThinkingToken = {},
                    options =
                        GenerationOptions(
                            reasoningBudget = 0,
                            apiProvider = ApiProvider.XAI,
                            modelId = "grok-4.3",
                        ),
                )

            assertEquals("fallback ok", result.assistantText)
            assertTrue(responseCalled)
            assertTrue(chatCalled)
        }

    @Test
    fun `completeSingleTurn does not fall back to Chat Completions for xai grok 420 family`() =
        runTest {
            listOf("grok-4.20-multi-agent", "grok-4.20-reasoning").forEach { model ->
                var chatCalled = false
                val service =
                    createSingleTurnService(
                        provider = "XAI",
                        modelId = model,
                        response = emptyTextResponse("unused"),
                        responseFailure = RuntimeException("responses unavailable"),
                        onParams = { chatCalled = true },
                    )

                val error =
                    kotlin
                        .runCatching {
                            service.completeSingleTurn(
                                sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "hi")),
                                systemPrompt = "system",
                                availableTools = emptyList(),
                                allowToolCall = false,
                                onTextToken = {},
                                onThinkingToken = {},
                                options =
                                    GenerationOptions(
                                        reasoningBudget = 0,
                                        apiProvider = ApiProvider.XAI,
                                        modelId = model,
                                    ),
                            )
                        }.exceptionOrNull()

                assertTrue(error!!.message!!.contains("responses unavailable"))
                assertFalse(chatCalled)
            }
        }

    // ── Characterization: provider branch and image cap (ENC-915 slice 2) ──────

    @Test
    @Tag("characterization")
    fun `characterization OPENAI provider uses Responses API first via fallback provider resolution`() =
        runTest {
            var responseParams: ResponseCreateParams? = null
            var chatCalled = false
            val service =
                createSingleTurnService(
                    provider = "OPENAI",
                    modelId = "gpt-5.2",
                    response = emptyTextResponse("ok"),
                    responseFailure = null,
                    onResponseParams = { responseParams = it },
                    onParams = { chatCalled = true },
                )

            val result =
                service.completeSingleTurn(
                    sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "hi")),
                    systemPrompt = "system",
                    availableTools = emptyList(),
                    allowToolCall = false,
                    onTextToken = {},
                    onThinkingToken = {},
                    options =
                        GenerationOptions(
                            reasoningBudget = 0,
                            chatId = ChatId("chat-123"),
                        ),
                )

            assertEquals("ok", result.assistantText)
            assertFalse(chatCalled)
            assertTrue(
                responseParams!!
                    .model()
                    .get()
                    .toString()
                    .contains("gpt-5.2"),
            )
            assertEquals("chat-123", responseParams!!.promptCacheKey().orElse(null))
        }

    @Test
    @Tag("characterization")
    fun `characterization non-OPENAI provider skips Responses API and uses Chat Completions`() =
        runTest {
            var responseCalled = false
            var chatCalled = false
            val service =
                createSingleTurnService(
                    provider = "OPENROUTER",
                    modelId = "openai/gpt-5.2",
                    response = emptyTextResponse("ok"),
                    responseFailure = null,
                    onResponseParams = { responseCalled = true },
                    onParams = { chatCalled = true },
                )

            val result =
                service.completeSingleTurn(
                    sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "hi")),
                    systemPrompt = "system",
                    availableTools = emptyList(),
                    allowToolCall = false,
                    onTextToken = {},
                    onThinkingToken = {},
                    options = GenerationOptions(reasoningBudget = 0),
                )

            assertEquals("ok", result.assistantText)
            assertTrue(chatCalled)
            assertFalse(responseCalled)
        }

    @Test
    @Tag("characterization")
    fun `characterization completeSingleTurn caps attached images at default maxImages`() =
        runTest {
            var capturedParams: ChatCompletionCreateParams? = null
            val service =
                createSingleTurnService(
                    onParams = { capturedParams = it },
                    response = emptyTextResponse("ok"),
                )
            val imageFile = createTempPngFile()

            try {
                val imageUri = imageFile.toURI().toString()
                service.completeSingleTurn(
                    sessionMessages =
                        listOf(
                            AgentLoopMessage(id = "u1", role = Role.USER, content = "what is this?", metadataJson = "null"),
                        ),
                    systemPrompt = "",
                    availableTools = emptyList(),
                    allowToolCall = false,
                    onTextToken = {},
                    onThinkingToken = {},
                    options = GenerationOptions(reasoningBudget = 0, imageUris = List(21) { imageUri }),
                )

                val messages = requireNotNull(capturedParams).messagesOrThrow()
                val userMsg = messages.first { it.isUser() }
                val imageParts = userMsg.asUser().contentOrThrow().asArrayOfContentParts().count { it.isImageUrl() }
                assertEquals(20, imageParts)
            } finally {
                imageFile.delete()
            }
        }

    // ── Helper ──────────────────────────────────────────────────────────────────

    private fun createSingleTurnService(
        response: StreamedOpenAiResponse,
        provider: String = "OPENAI",
        modelId: String = "openai/gpt-5.2",
        onParams: (ChatCompletionCreateParams) -> Unit = {},
        onResponseParams: (ResponseCreateParams) -> Unit = {},
        responseFailure: Throwable? = RuntimeException("force chat fallback"),
        toolStreamGatePort: ToolStreamGatePort = FakeToolStreamGatePort(),
        zaiSampling: Boolean = false,
        explicitCacheControl: Boolean = false,
    ): BaseOpenAiSdkInferenceService =
        if (provider == "XAI") {
            TestableXaiSingleTurnService(
                client = client,
                modelId = modelId,
                loggingPort = loggingPort,
                stubResponse = response,
                onParams = onParams,
                onResponseParams = onResponseParams,
                responseFailure = responseFailure,
                toolStreamGatePort = toolStreamGatePort,
            )
        } else {
            TestableSingleTurnService(
                client = client,
                modelId = modelId,
                provider = provider,
                loggingPort = loggingPort,
                stubResponse = response,
                onParams = onParams,
                onResponseParams = onResponseParams,
                responseFailure = responseFailure,
                toolStreamGatePort = toolStreamGatePort,
                zaiSampling = zaiSampling,
                explicitCacheControl = explicitCacheControl,
            )
        }

    private fun emptyTextResponse(text: String = "") =
        StreamedOpenAiResponse(
            emittedAny = text.isNotEmpty(),
            functionCalls = emptyList(),
            responseId = "resp_stub",
            providerToolCallIds = emptyList(),
            providerToolItemIds = emptyList(),
            assistantMessageText = text,
        )

    private fun createService(): TestableBaseOpenAiSdkInferenceService =
        TestableBaseOpenAiSdkInferenceService(
            client = client,
            modelId = "openai/gpt-5.2",
            provider = "OPENROUTER",
            modelType = ModelType.THINKING,
            baseUrl = "https://openrouter.ai/api/v1",
            loggingPort = loggingPort,
        )

    private class TestableSingleTurnService(
        client: OpenAIClient,
        modelId: String,
        provider: String,
        loggingPort: LoggingPort,
        private val stubResponse: StreamedOpenAiResponse,
        private val onParams: (ChatCompletionCreateParams) -> Unit,
        private val onResponseParams: (ResponseCreateParams) -> Unit,
        private val responseFailure: Throwable?,
        toolStreamGatePort: ToolStreamGatePort,
        private val zaiSampling: Boolean,
        private val explicitCacheControl: Boolean = false,
    ) : TestableBaseOpenAiSdkInferenceService(
            client = client,
            modelId = modelId,
            provider = provider,
            modelType = ModelType.FAST,
            baseUrl = null,
            loggingPort = loggingPort,
            toolStreamGatePort = toolStreamGatePort,
        ) {
        override fun supportsExplicitCacheControl(requestModelId: String): Boolean = explicitCacheControl

        override fun toApiTemperature(value: Float): Double =
            if (zaiSampling) {
                ZaiSamplingParams.toApiDouble(value)
            } else {
                super.toApiTemperature(value)
            }

        override fun toApiTopP(value: Float): Double =
            if (zaiSampling) {
                ZaiSamplingParams.toApiDouble(value)
            } else {
                super.toApiTopP(value)
            }

        override suspend fun streamResponses(
            params: ResponseCreateParams,
            chatId: ChatId?,
            userMessageId: MessageId?,
            assistantMessageId: MessageId?,
            emitEvent: suspend (InferenceEvent) -> Unit,
        ): StreamedOpenAiResponse {
            onResponseParams(params)
            responseFailure?.let { throw it }
            stubResponse.assistantMessageText.takeIf { it.isNotBlank() }?.let {
                emitEvent(InferenceEvent.PartialResponse(it, ModelType.FAST))
            }
            return stubResponse
        }

        override suspend fun streamChatCompletions(
            params: ChatCompletionCreateParams,
            chatId: ChatId?,
            userMessageId: MessageId?,
            assistantMessageId: MessageId?,
            emitEvent: suspend (InferenceEvent) -> Unit,
        ): StreamedOpenAiResponse {
            onParams(params)
            stubResponse.assistantMessageText.takeIf { it.isNotBlank() }?.let {
                emitEvent(InferenceEvent.PartialResponse(it, ModelType.FAST))
            }
            return stubResponse
        }
    }

    private class RecordingToolStreamGatePort : ToolStreamGatePort {
        val pushCalls = mutableListOf<Pair<ToolStreamGateHandle, String>>()

        override fun create(allowToolCall: Boolean, toolCallFormat: AgentLoopToolCallFormat): ToolStreamGateHandle = ToolStreamGateHandle(nativeHandle = Unit)

        override fun reset(handle: ToolStreamGateHandle) {}

        override fun push(
            handle: ToolStreamGateHandle,
            chunk: String,
        ): ToolStreamGatePushResult {
            pushCalls.add(handle to chunk)
            return ToolStreamGatePushResult(emittedPrefix = chunk)
        }

        override fun finish(
            handle: ToolStreamGateHandle,
            hasNativeToolCalls: Boolean,
        ): ToolStreamGateFinish = ToolStreamGateFinish(trailingFlush = "", hasToolMarker = false)

        override fun bufferedText(handle: ToolStreamGateHandle): String = ""

        override fun hasToolMarkup(handle: ToolStreamGateHandle): Boolean = false
    }

    @Test
    fun `completeSingleTurn throws InferenceNetworkException when client throws IOException`() =
        runTest {
            val service =
                object : TestableBaseOpenAiSdkInferenceService(
                    client = client,
                    modelId = "gpt-4o",
                    provider = "OPENAI",
                    modelType = ModelType.FAST,
                    baseUrl = null,
                    loggingPort = loggingPort,
                ) {
                    override suspend fun streamResponses(
                        params: ResponseCreateParams,
                        chatId: ChatId?,
                        userMessageId: MessageId?,
                        assistantMessageId: MessageId?,
                        emitEvent: suspend (InferenceEvent) -> Unit,
                    ): StreamedOpenAiResponse = throw java.io.IOException("Connection reset")

                    override suspend fun streamChatCompletions(
                        params: ChatCompletionCreateParams,
                        chatId: ChatId?,
                        userMessageId: MessageId?,
                        assistantMessageId: MessageId?,
                        emitEvent: suspend (InferenceEvent) -> Unit,
                    ): StreamedOpenAiResponse = throw java.io.IOException("Connection reset")
                }

            val exception =
                org.junit.jupiter.api.assertThrows<InferenceNetworkException> {
                    service.completeSingleTurn(
                        sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "hi", metadataJson = "null")),
                        systemPrompt = "",
                        availableTools = emptyList(),
                        allowToolCall = false,
                        onTextToken = {},
                        onThinkingToken = {},
                        options = GenerationOptions(reasoningBudget = 0),
                    )
                }

            assertEquals("OPENAI", exception.provider)
            assertEquals("[OPENAI] Network error: Connection reset", exception.message)
            assertTrue(exception.cause is java.io.IOException)
        }

    private fun createTempPngFile(): File {
        val file = File.createTempFile("test_image", ".png")
        // Minimal PNG signature + dummy body (enough for MIME detection)
        val pngSignature =
            intArrayOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).map { it.toByte() }.toByteArray()
        file.writeBytes(pngSignature + ByteArray(32))
        return file
    }

    private open class TestableBaseOpenAiSdkInferenceService(
        client: OpenAIClient,
        modelId: String,
        provider: String,
        modelType: ModelType,
        baseUrl: String?,
        loggingPort: LoggingPort,
        toolStreamGatePort: ToolStreamGatePort = FakeToolStreamGatePort(),
    ) : BaseOpenAiSdkInferenceService(
            client = client,
            modelId = modelId,
            provider = provider,
            modelType = modelType,
            baseUrl = baseUrl,
            loggingPort = loggingPort,
            toolStreamGatePort = toolStreamGatePort,
        ) {
        override val tag: String = "BaseOpenAiSdkInferenceServiceTest"

        fun describe(throwable: Throwable): String = describeException(throwable as Exception)
    }

    private class TestableXaiSingleTurnService(
        client: OpenAIClient,
        modelId: String,
        loggingPort: LoggingPort,
        private val stubResponse: StreamedOpenAiResponse,
        private val onParams: (ChatCompletionCreateParams) -> Unit,
        private val onResponseParams: (ResponseCreateParams) -> Unit,
        private val responseFailure: Throwable?,
        toolStreamGatePort: ToolStreamGatePort,
    ) : XaiInferenceServiceImpl(
        client = client,
        modelId = modelId,
        modelType = ModelType.FAST,
        baseUrl = null,
        loggingPort = loggingPort,
        toolStreamGatePort = toolStreamGatePort,
    ) {
        override suspend fun streamResponses(
            params: ResponseCreateParams,
            chatId: ChatId?,
            userMessageId: MessageId?,
            assistantMessageId: MessageId?,
            emitEvent: suspend (InferenceEvent) -> Unit,
        ): StreamedOpenAiResponse {
            onResponseParams(params)
            responseFailure?.let { throw it }
            stubResponse.assistantMessageText.takeIf { it.isNotBlank() }?.let {
                emitEvent(InferenceEvent.PartialResponse(it, ModelType.FAST))
            }
            return stubResponse
        }

        override suspend fun streamChatCompletions(
            params: ChatCompletionCreateParams,
            chatId: ChatId?,
            userMessageId: MessageId?,
            assistantMessageId: MessageId?,
            emitEvent: suspend (InferenceEvent) -> Unit,
        ): StreamedOpenAiResponse {
            onParams(params)
            stubResponse.assistantMessageText.takeIf { it.isNotBlank() }?.let {
                emitEvent(InferenceEvent.PartialResponse(it, ModelType.FAST))
            }
            return stubResponse
        }
    }
}
