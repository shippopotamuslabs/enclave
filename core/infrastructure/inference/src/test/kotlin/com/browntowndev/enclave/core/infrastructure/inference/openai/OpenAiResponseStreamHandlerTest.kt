@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the OpenAI Java SDK surface (third-party SDK boundary).
package com.browntowndev.enclave.core.infrastructure.inference.openai

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.openai.models.responses.Response
import com.openai.models.responses.ResponseCompletedEvent
import com.openai.models.responses.ResponseErrorEvent
import com.openai.models.responses.ResponseFailedEvent
import com.openai.models.responses.ResponseIncompleteEvent
import com.openai.models.responses.ResponseReasoningTextDeltaEvent
import com.openai.models.responses.ResponseReasoningTextDoneEvent
import com.openai.models.responses.ResponseRefusalDeltaEvent
import com.openai.models.responses.ResponseRefusalDoneEvent
import com.openai.models.responses.ResponseStreamEvent
import com.openai.models.responses.ResponseOutputItem
import com.openai.models.responses.ResponseOutputItemDoneEvent
import com.openai.models.responses.ResponseOutputMessage
import com.openai.models.responses.ResponseOutputText
import com.openai.models.responses.ResponseTextDeltaEvent
import com.openai.models.responses.ResponseTextDoneEvent
import com.openai.models.responses.ResponseUsage
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import java.util.Optional
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OpenAiResponseStreamHandlerTest {
    private val loggingPort = FakeLoggingPort()
    private val emittedEvents = mutableListOf<InferenceEvent>()
    private val emitEvent: suspend (InferenceEvent) -> Unit = { emittedEvents.add(it) }

    @org.junit.Before
    fun clearEmittedEvents() {
        emittedEvents.clear()
    }

    private fun createHandler(
        chatId: ChatId? = null,
        userMessageId: MessageId? = null,
        assistantMessageId: MessageId? = null,
    ) = OpenAiResponseStreamHandler(
        provider = "TEST",
        modelId = "test-model",
        modelType = ModelType.THINKING,
        loggingPort = loggingPort,
        tag = "TestHandler",
        chatId = chatId,
        userMessageId = userMessageId,
        assistantMessageId = assistantMessageId,
        emitEvent = emitEvent,
    )

    // ── novelStreamSuffix ────────────────────────────────────────────────────

    @Test
    fun `novelStreamSuffix returns full text when no incremental chunks were emitted`() {
        assertEquals("full response", novelStreamSuffix(streamedText = "", finalizedText = "full response"))
    }

    @Test
    fun `novelStreamSuffix returns only missing suffix when done event follows deltas`() {
        assertEquals(" world", novelStreamSuffix(streamedText = "Hello", finalizedText = "Hello world"))
    }

    @Test
    fun `novelStreamSuffix avoids duplicate emission when done text matches streamed text`() {
        assertEquals("", novelStreamSuffix(streamedText = "Hello world", finalizedText = "Hello world"))
    }

    @Test
    fun `novelStreamSuffix returns empty string when finalized text is empty`() {
        assertEquals("", novelStreamSuffix(streamedText = "some text", finalizedText = ""))
    }

    @Test
    fun `novelStreamSuffix handles partial prefix overlap`() {
        assertEquals("xyz", novelStreamSuffix(streamedText = "ab", finalizedText = "abxyz"))
    }

    // ── handleStreamTermination ──────────────────────────────────────────────

    @Test
    fun `handleStreamTermination returns state when substantial text was streamed`() {
        val handler = createHandler()
        val state = StreamState(emittedAny = true)
        state.streamedAssistantMessage.append("x".repeat(MIN_SALVAGEABLE_STREAM_CHARS))
        val result = handler.handleStreamTermination(state, "stream ended unexpectedly", "checking next event")
        assertNotNull(result)
        assertEquals(state, result)
    }

    @Test
    fun `handleStreamTermination returns state when complete tool calls were buffered`() {
        val handler = createHandler()
        val state = StreamState(emittedAny = true)
        state.toolCallRequests +=
            ToolCallRequest(
                toolName = "search",
                argumentsJson = """{"q":"test"}""",
                provider = "TEST",
                modelType = ModelType.THINKING,
                chatId = null,
                userMessageId = null,
            )
        val result = handler.handleStreamTermination(state, "stream ended unexpectedly", "checking next event")
        assertNotNull(result)
    }

    @Test
    fun `handleStreamTermination returns null for short partial so retry path can replay`() {
        val handler = createHandler()
        val state = StreamState(emittedAny = true)
        state.streamedAssistantMessage.append("only a few words")
        val result = handler.handleStreamTermination(state, "stream ended unexpectedly", "checking next event")
        assertNull(result)
    }

    @Test
    fun `handleStreamTermination returns null when nothing was emitted`() {
        val handler = createHandler()
        val state = StreamState(emittedAny = false)
        val result = handler.handleStreamTermination(state, "stream ended unexpectedly", "checking next event")
        assertNull(result)
    }

    @Test
    fun `handleStreamTermination returns null for non-recoverable error`() {
        val handler = createHandler()
        val state = StreamState(emittedAny = true)
        // "connection refused" became a transient transport message with the model
        // API retry feature; a permanent auth failure is the non-recoverable sample.
        val result = handler.handleStreamTermination(state, "401 unauthorized: invalid api key", "reading next event")
        assertNull(result)
    }

    // ── toStreamedResponse ────────────────────────────────────────────────────

    @Test
    fun `toStreamedResponse maps all state fields correctly`() {
        val handler = createHandler()
        val state =
            StreamState(
                emittedAny = true,
            )
        state.toolCallRequests +=
            ToolCallRequest(
                toolName = "search",
                argumentsJson = """{"q":"test"}""",
                provider = "TEST",
                modelType = ModelType.THINKING,
                chatId = null,
                userMessageId = null,
            )
        state.responseId = "resp_123"
        state.providerToolCallIds += "call_456"
        state.providerToolItemIds += "item_789"
        state.streamedAssistantMessage.append("Hello world")

        val result = handler.toStreamedResponse(state)
        assertTrue(result.emittedAny)
        assertEquals(1, result.functionCalls.size)
        assertEquals("search", result.functionCalls[0].toolName)
        assertEquals("resp_123", result.responseId)
        assertEquals(listOf("call_456"), result.providerToolCallIds)
        assertEquals(listOf("item_789"), result.providerToolItemIds)
        assertEquals("Hello world", result.assistantMessageText)
    }

    @Test
    fun `toStreamedResponse maps empty state to default values`() {
        val handler = createHandler()
        val state = StreamState()

        val result = handler.toStreamedResponse(state)
        assertFalse(result.emittedAny)
        assertTrue(result.functionCalls.isEmpty())
        assertNull(result.responseId)
        assertTrue(result.providerToolCallIds.isEmpty())
        assertTrue(result.providerToolItemIds.isEmpty())
        assertEquals("", result.assistantMessageText)
    }

    // ── handleEvent: output text ─────────────────────────────────────────────

    @Test
    fun `handleEvent emits partial response for output text delta`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()
            val event = mockk<ResponseStreamEvent>(relaxed = true)
            val delta = mockk<ResponseTextDeltaEvent>()
            every { delta.deltaOrThrow() } returns "Hello"
            every { delta.itemIdOrThrow() } returns "item_1"
            every { delta.outputIndexOrThrow() } returns 0L
            every { delta.contentIndexOrThrow() } returns 0L
            every { event.isOutputTextDelta() } returns true
            every { event.isOutputTextDone() } returns false
            every { event.outputTextDelta() } returns Optional.of(delta)

            handler.handleEvent(event, state)

            assertEquals(1, emittedEvents.size)
            val partial = emittedEvents.single() as InferenceEvent.PartialResponse
            assertEquals("Hello", partial.chunk)
            assertTrue(state.emittedAny)
            assertEquals("Hello", state.streamedAssistantMessage.toString())
            assertEquals(1, state.outputTextDeltaCount)
        }

    @Test
    fun `handleEvent emits fallback partial for output text done with novel suffix`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()
            val key = "item_1:0:0"
            state.outputTextByPart[key] = StringBuilder("Hello")
            val event = mockk<ResponseStreamEvent>(relaxed = true)
            val done = mockk<ResponseTextDoneEvent>()
            every { done.textOrThrow() } returns "Hello world"
            every { done.itemIdOrThrow() } returns "item_1"
            every { done.outputIndexOrThrow() } returns 0L
            every { done.contentIndexOrThrow() } returns 0L
            every { event.isOutputTextDelta() } returns false
            every { event.isOutputTextDone() } returns true
            every { event.outputTextDone() } returns Optional.of(done)

            handler.handleEvent(event, state)

            assertEquals(1, emittedEvents.size)
            val partial = emittedEvents.single() as InferenceEvent.PartialResponse
            assertEquals(" world", partial.chunk)
            assertEquals(" world", state.streamedAssistantMessage.toString())
        }

    @Test
    fun `handleEvent reconciles truncated deltas from output item done message`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()
            state.streamedAssistantMessage.append(
                "I'll immediately proceed to append_blocks with artifact hbWxQYaTV7WyJ39rLRiq9to9LCu2 and pop",
            )

            val finalizedText =
                "I'll immediately proceed to append_blocks with artifact hbWxQYaTV7WyJ39rLRiq9to9LCu2 " +
                    "and populate the document with the requested sections."
            val message =
                ResponseOutputMessage
                    .builder()
                    .id("msg_1")
                    .content(
                        listOf(
                            ResponseOutputMessage.Content.ofOutputText(
                                ResponseOutputText
                                    .builder()
                                    .text(finalizedText)
                                    .annotations(emptyList())
                                    .build(),
                            ),
                        ),
                    ).status(ResponseOutputMessage.Status.COMPLETED)
                    .build()
            val item = ResponseOutputItem.ofMessage(message)
            val doneEvent = mockk<ResponseOutputItemDoneEvent>()
            every { doneEvent.itemOrThrow() } returns item
            val event = mockk<ResponseStreamEvent>(relaxed = true)
            every { event.isOutputItemDone() } returns true
            every { event.outputItemDone() } returns Optional.of(doneEvent)

            handler.handleEvent(event, state)

            assertEquals(1, emittedEvents.size)
            val partial = emittedEvents.single() as InferenceEvent.PartialResponse
            assertEquals("ulate the document with the requested sections.", partial.chunk)
            assertEquals(finalizedText, state.streamedAssistantMessage.toString())
        }

    @Test
    fun `handleEvent reconciles truncated deltas from response completed message output`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()
            state.streamedAssistantMessage.append("I'll immed")

            val finalizedText =
                "I'll immediately proceed to append_blocks with artifact hbWxQYaTV7WyJ39rLRiq9to9LCu2."
            val message =
                ResponseOutputMessage
                    .builder()
                    .id("msg_2")
                    .content(
                        listOf(
                            ResponseOutputMessage.Content.ofOutputText(
                                ResponseOutputText
                                    .builder()
                                    .text(finalizedText)
                                    .annotations(emptyList())
                                    .build(),
                            ),
                        ),
                    ).status(ResponseOutputMessage.Status.COMPLETED)
                    .build()
            val item = ResponseOutputItem.ofMessage(message)
            val response = mockk<Response>()
            every { response.idOrThrow() } returns "resp_1"
            every { response.outputOrThrow() } returns listOf(item)
            every { response.usage() } returns Optional.empty()
            val completed = mockk<ResponseCompletedEvent>()
            every { completed.responseOrThrow() } returns response
            val event = mockk<ResponseStreamEvent>(relaxed = true)
            every { event.isCompleted() } returns true
            every { event.completed() } returns Optional.of(completed)

            handler.handleEvent(event, state)

            assertEquals(1, emittedEvents.size)
            val partial = emittedEvents.single() as InferenceEvent.PartialResponse
            assertEquals("iately proceed to append_blocks with artifact hbWxQYaTV7WyJ39rLRiq9to9LCu2.", partial.chunk)
            assertEquals(finalizedText, state.streamedAssistantMessage.toString())
        }

    // ── handleEvent: reasoning ───────────────────────────────────────────────

    @Test
    fun `handleEvent emits thinking for reasoning text delta`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()
            val event = mockk<ResponseStreamEvent>(relaxed = true)
            val delta = mockk<ResponseReasoningTextDeltaEvent>()
            every { delta.deltaOrThrow() } returns "think"
            every { delta.itemIdOrThrow() } returns "item_r"
            every { delta.outputIndexOrThrow() } returns 0L
            every { delta.contentIndexOrThrow() } returns 0L
            every { event.isReasoningTextDelta() } returns true
            every { event.reasoningTextDelta() } returns Optional.of(delta)

            handler.handleEvent(event, state)

            assertEquals(1, emittedEvents.size)
            val thinking = emittedEvents.single() as InferenceEvent.Thinking
            assertEquals("think", thinking.chunk)
            assertEquals(1, state.reasoningTextDeltaCount)
        }

    @Test
    fun `handleEvent emits thinking fallback for reasoning text done`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()
            val key = "item_r:0:0"
            state.reasoningTextByPart[key] = StringBuilder("think")
            val event = mockk<ResponseStreamEvent>(relaxed = true)
            val done = mockk<ResponseReasoningTextDoneEvent>()
            every { done.textOrThrow() } returns "thinking more"
            every { done.itemIdOrThrow() } returns "item_r"
            every { done.outputIndexOrThrow() } returns 0L
            every { done.contentIndexOrThrow() } returns 0L
            every { event.isReasoningTextDone() } returns true
            every { event.reasoningTextDone() } returns Optional.of(done)

            handler.handleEvent(event, state)

            assertEquals(1, emittedEvents.size)
            val thinking = emittedEvents.single() as InferenceEvent.Thinking
            assertEquals("ing more", thinking.chunk)
        }

    // ── handleEvent: refusal ─────────────────────────────────────────────────

    @Test
    fun `handleEvent emits partial response for refusal delta`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()
            val event = mockk<ResponseStreamEvent>(relaxed = true)
            val refusalDelta = mockk<ResponseRefusalDeltaEvent>()
            every { refusalDelta.deltaOrThrow() } returns "No."
            every { refusalDelta.itemIdOrThrow() } returns "item_ref"
            every { refusalDelta.outputIndexOrThrow() } returns 0L
            every { refusalDelta.contentIndexOrThrow() } returns 0L
            every { event.isRefusalDelta() } returns true
            every { event.refusalDelta() } returns Optional.of(refusalDelta)

            handler.handleEvent(event, state)

            assertEquals(1, emittedEvents.size)
            val partial = emittedEvents.single() as InferenceEvent.PartialResponse
            assertEquals("No.", partial.chunk)
            assertTrue(state.emittedAny)
            assertEquals("No.", state.streamedAssistantMessage.toString())
        }

    @Test
    fun `handleEvent emits fallback partial for refusal done`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()
            val key = "item_ref:0:0"
            state.refusalTextByPart[key] = StringBuilder("No")
            val event = mockk<ResponseStreamEvent>(relaxed = true)
            val done = mockk<ResponseRefusalDoneEvent>()
            every { done.refusalOrThrow() } returns "No thanks"
            every { done.itemIdOrThrow() } returns "item_ref"
            every { done.outputIndexOrThrow() } returns 0L
            every { done.contentIndexOrThrow() } returns 0L
            every { event.isRefusalDone() } returns true
            every { event.refusalDone() } returns Optional.of(done)

            handler.handleEvent(event, state)

            assertEquals(1, emittedEvents.size)
            val partial = emittedEvents.single() as InferenceEvent.PartialResponse
            assertEquals(" thanks", partial.chunk)
        }

    // ── handleEvent: lifecycle ───────────────────────────────────────────────

    @Test
    fun `handleEvent sets response id on completed`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()
            val event = mockk<ResponseStreamEvent>(relaxed = true)
            val completed = mockk<ResponseCompletedEvent>()
            val response = mockk<Response>()
            val usage = mockk<ResponseUsage>()
            val inputDetails = mockk<ResponseUsage.InputTokensDetails>()
            val outputDetails = mockk<ResponseUsage.OutputTokensDetails>()
            every { response.idOrThrow() } returns "resp_done"
            every { response.outputOrThrow() } returns emptyList()
            every { response.usage() } returns Optional.of(usage)
            every { usage.inputTokensOrThrow() } returns 1_000L
            every { usage.outputTokensOrThrow() } returns 200L
            every { usage.inputTokensDetailsOrThrow() } returns inputDetails
            every { usage.outputTokensDetailsOrThrow() } returns outputDetails
            every { inputDetails.cachedTokensOrThrow() } returns 400L
            every { inputDetails.cacheWriteTokens() } returns Optional.of(0L)
            every { inputDetails._allProperties() } returns emptyMap()
            every { outputDetails.reasoningTokensOrThrow() } returns 0L
            every { usage._allProperties() } returns emptyMap()
            every { completed.responseOrThrow() } returns response
            every { event.isCompleted() } returns true
            every { event.completed() } returns Optional.of(completed)

            handler.handleEvent(event, state)

            assertEquals("resp_done", state.responseId)
            val streamed = handler.toStreamedResponse(state)
            assertEquals(1_000, streamed.inputTokens)
            assertEquals(200, streamed.outputTokens)
            assertEquals(400, streamed.cacheReadInputTokens)
            assertTrue(loggingPort.debugCalls.any { it.first == "TestHandler" })
        }

    @Test
    fun `handleEvent sets response id on incomplete`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()
            val event = mockk<ResponseStreamEvent>(relaxed = true)
            val incomplete = mockk<ResponseIncompleteEvent>()
            val response = mockk<Response>()
            every { response.idOrThrow() } returns "resp_partial"
            every { response.usage() } returns Optional.empty()
            every { response.incompleteDetails() } returns Optional.empty()
            every { incomplete.responseOrThrow() } returns response
            every { event.isIncomplete() } returns true
            every { event.incomplete() } returns Optional.of(incomplete)

            handler.handleEvent(event, state)

            assertEquals("resp_partial", state.responseId)
        }

    @Test
    fun `handleEvent throws on failed when not recoverable`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()
            val event = mockk<ResponseStreamEvent>(relaxed = true)
            val failed = mockk<ResponseFailedEvent>()
            val response = mockk<com.openai.models.responses.Response>()
            every { response.error() } returns Optional.of(mockk { every { messageOrThrow() } returns "fatal" })
            every { failed.responseOrThrow() } returns response
            every { event.isFailed() } returns true
            every { event.failed() } returns Optional.of(failed)

            assertFailsWith<RuntimeException> {
                handler.handleEvent(event, state)
            }
        }

    @Test
    fun `handleEvent recovers from failed after partial output`() =
        runTest {
            val handler = createHandler()
            val state = StreamState(emittedAny = true)
            state.streamedAssistantMessage.append("p".repeat(MIN_SALVAGEABLE_STREAM_CHARS))
            val event = mockk<ResponseStreamEvent>(relaxed = true)
            val failed = mockk<ResponseFailedEvent>()
            val response = mockk<com.openai.models.responses.Response>()
            every { response.error() } returns
                Optional.of(mockk { every { messageOrThrow() } returns "stream ended unexpectedly" })
            every { failed.responseOrThrow() } returns response
            every { event.isFailed() } returns true
            every { event.failed() } returns Optional.of(failed)

            val result = handler.handleEvent(event, state)

            assertEquals(state, result)
            assertTrue(loggingPort.warningCalls.any { it.first == "TestHandler" })
        }

    @Test
    fun `handleEvent throws on stream error when not recoverable`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()
            val event = mockk<ResponseStreamEvent>(relaxed = true)
            val errorEvent = mockk<ResponseErrorEvent>()
            every { errorEvent.messageOrThrow() } returns "broken pipe"
            every { event.isError() } returns true
            every { event.error() } returns Optional.of(errorEvent)

            assertFailsWith<RuntimeException> {
                handler.handleEvent(event, state)
            }
        }

    @Test
    fun `handleEvent ignores created lifecycle event without logging`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()
            val event = mockk<ResponseStreamEvent>(relaxed = true)
            every { event.isCreated() } returns true

            handler.handleEvent(event, state)

            assertTrue(loggingPort.debugCalls.isEmpty())
            assertTrue(loggingPort.warningCalls.isEmpty())
            assertTrue(emittedEvents.isEmpty())
        }

    @Test
    fun `handleEvent logs warning for unrecognized event`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()
            val event = mockk<ResponseStreamEvent>(relaxed = true)
            every { event.toString() } returns "UnknownEventPayload"

            handler.handleEvent(event, state)

            assertTrue(
                loggingPort.warningCalls.any {
                    it.first == "TestHandler" && it.second.contains("unrecognized event")
                },
            )
        }

    // ── handleEvent: tool calls ──────────────────────────────────────────────

    @Test
    fun `multiple function_call_arguments_done events accumulate both tool calls`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()

            val firstEvent = mockk<ResponseStreamEvent>(relaxed = true)
            val firstCallDone =
                mockFunctionCallArgumentsDoneEvent(
                    itemId = "call_1",
                    arguments = """{"query":"first search"}""",
                )
            every { firstEvent.isFunctionCallArgumentsDone() } returns true
            every { firstEvent.functionCallArgumentsDone() } returns Optional.of(firstCallDone)
            state.capturedFunctionCallByKey["call_1"] =
                CapturedFunctionCall("call_1", "call_1", "web_search", "{\"query\":\"first search\"}")

            handler.handleEvent(firstEvent, state)
            assertEquals("web_search", state.toolCallRequests.firstOrNull()?.toolName)

            val secondEvent = mockk<ResponseStreamEvent>(relaxed = true)
            val secondCallDone =
                mockFunctionCallArgumentsDoneEvent(
                    itemId = "call_2",
                    arguments = """{"question":"describe this image"}""",
                )
            every { secondEvent.isFunctionCallArgumentsDone() } returns true
            every { secondEvent.functionCallArgumentsDone() } returns Optional.of(secondCallDone)
            state.capturedFunctionCallByKey["call_2"] =
                CapturedFunctionCall("call_2", "call_2", "attached_image_inspect", "{\"question\":\"describe this image\"}")

            handler.handleEvent(secondEvent, state)

            assertEquals("web_search", state.toolCallRequests[0].toolName)
            assertEquals("attached_image_inspect", state.toolCallRequests[1].toolName)
            assertEquals(listOf("call_1", "call_2"), state.providerToolCallIds)
            assertEquals(listOf("call_1", "call_2"), state.providerToolItemIds)
        }

    @Test
    fun `handleEvent dispatches function_call_arguments_done and captures tool call`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()

            val event = mockk<ResponseStreamEvent>(relaxed = true)
            val functionCallDone =
                mockFunctionCallArgumentsDoneEvent(
                    itemId = "fc_1",
                    arguments = """{"query":"test"}""",
                )
            every { event.isFunctionCallArgumentsDone() } returns true
            every { event.functionCallArgumentsDone() } returns Optional.of(functionCallDone)
            state.capturedFunctionCallByKey["fc_1"] =
                CapturedFunctionCall("fc_1", "fc_1", "web_search", "{\"query\":\"test\"}")

            handler.handleEvent(event, state)
            assertNotNull(state.toolCallRequests.firstOrNull())
            assertEquals("web_search", state.toolCallRequests.firstOrNull()?.toolName)
        }

    @Test
    fun `handleEvent ignores function call arguments delta without logging`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()
            val event = mockk<ResponseStreamEvent>(relaxed = true)
            every { event.isFunctionCallArgumentsDelta() } returns true

            handler.handleEvent(event, state)

            assertTrue(loggingPort.debugCalls.isEmpty())
            assertTrue(loggingPort.warningCalls.isEmpty())
            assertTrue(emittedEvents.isEmpty())
        }

    @Test
    fun `handleEvent captures tool call regardless of tool call configuration`() =
        runTest {
            val handler = createHandler()
            val state = StreamState()

            val event = mockk<ResponseStreamEvent>(relaxed = true)
            val functionCallDone =
                mockFunctionCallArgumentsDoneEvent(
                    itemId = "call_1",
                    arguments = """{"query":"test"}""",
                )
            every { event.isFunctionCallArgumentsDone() } returns true
            every { event.functionCallArgumentsDone() } returns Optional.of(functionCallDone)

            handler.handleEvent(event, state)
            assertEquals(1, state.toolCallRequests.size)
            assertEquals("web_search", state.toolCallRequests[0].toolName)
        }

    private fun mockFunctionCallArgumentsDoneEvent(
        itemId: String,
        arguments: String,
    ): com.openai.models.responses.ResponseFunctionCallArgumentsDoneEvent {
        val functionCallDone = mockk<com.openai.models.responses.ResponseFunctionCallArgumentsDoneEvent>()
        every { functionCallDone.itemIdOrThrow() } returns itemId
        every { functionCallDone.arguments() } returns Optional.of(arguments)
        return functionCallDone
    }
}
