package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.util.SystemClock

import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.telemetry.CorrelationIdGenerator
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.domain.model.error.AgentFailureException
import com.browntowndev.enclave.domain.model.error.InferenceBusyException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.telemetry.TelemetryTestFixtures
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChatGenerationAccumulatorManagerTest {
    @Test
    fun `non crew mode accumulates streaming state onto default assistant message`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            manager.reduce(MessageGenerationState.Processing(ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.ThinkingLive("thinking", ModelType.DEFAULT))
            val result = manager.reduce(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.Finished(ModelType.DEFAULT))

            val snapshot = result.messages.getValue(MessageId("assistant"))
            assertEquals(MessageState.GENERATING, snapshot.messageState)
            assertEquals("thinking", snapshot.thinkingRaw)
            assertEquals("answer", snapshot.content)
            assertEquals(null, snapshot.pipelineStep)
            assertTrue(manager.messages.getValue(MessageId("assistant")).isComplete)
        }

    @Test
    fun `failed default send leaves pipelineStep null`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),
                )

            manager.reduce(MessageGenerationState.Processing(ModelType.DEFAULT))
            val failed =
                manager.reduce(
                    MessageGenerationState.Failed(IllegalStateException("boom"), ModelType.DEFAULT),
                )

            val snapshot = failed.messages.getValue(MessageId("assistant"))
            assertEquals(null, snapshot.pipelineStep)
        }

    @Test
    fun `model api retry keeps partial streamed content`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            manager.reduce(MessageGenerationState.GeneratingText("partial doc", ModelType.DEFAULT))
            val cleared =
                manager.reduce(
                    MessageGenerationState.ModelApiRetryScheduled(
                        attempt = 1,
                        maxAttempts = 3,
                        delayMs = 1_000L,
                        modelType = ModelType.DEFAULT,
                    ),
                )

            val snapshot = cleared.messages.getValue(MessageId("assistant"))
            assertEquals("partial doc", snapshot.content)
            assertEquals("", snapshot.thinkingRaw)
            assertEquals(MessageState.PROCESSING, snapshot.messageState)
            assertEquals(1, snapshot.transcriptSegments.size)
            assertEquals(
                "partial doc",
                (snapshot.transcriptSegments.single() as MessageTranscriptSegment.AssistantText).text,
            )
            assertTrue(snapshot.telemetryRows.isEmpty())
        }

    @Test
    fun `model api retry keeps telemetry captured before retry`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            manager.reduce(MessageGenerationState.GeneratingText("partial", ModelType.DEFAULT))
            manager.reduce(
                MessageGenerationState.TelemetryCaptured(
                    telemetry = TelemetryTestFixtures.telOpenAi1,
                    modelType = ModelType.DEFAULT,
                ),
            )
            val cleared =
                manager.reduce(
                    MessageGenerationState.ModelApiRetryScheduled(
                        attempt = 1,
                        maxAttempts = 3,
                        delayMs = 1_000L,
                        modelType = ModelType.DEFAULT,
                    ),
                )

            assertEquals(
                listOf(TelemetryTestFixtures.telOpenAi1.id),
                cleared.messages
                    .getValue(MessageId("assistant"))
                    .telemetryRows
                    .map { it.id },
            )
            assertEquals("partial", cleared.messages.getValue(MessageId("assistant")).content)
        }

    @Test
    fun `model api retry keeps emitted segments and retried thinking starts a fresh segment`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            manager.reduce(MessageGenerationState.ThinkingLive("wave1", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.GeneratingText("text1", ModelType.DEFAULT))
            manager.reduce(
                MessageGenerationState.ModelApiRetryScheduled(
                    attempt = 1,
                    maxAttempts = 3,
                    delayMs = 1_000L,
                    modelType = ModelType.DEFAULT,
                ),
            )
            manager.reduce(MessageGenerationState.ThinkingLive("wave2", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.GeneratingText("text2", ModelType.DEFAULT))

            val segs = manager.messages.getValue(MessageId("assistant")).toTranscriptSegments()
            assertEquals(4, segs.size)
            assertEquals("wave1", (segs[0] as MessageTranscriptSegment.Thinking).text)
            assertEquals("text1", (segs[1] as MessageTranscriptSegment.AssistantText).text)
            assertEquals("wave2", (segs[2] as MessageTranscriptSegment.Thinking).text)
            assertEquals("text2", (segs[3] as MessageTranscriptSegment.AssistantText).text)
            assertEquals(listOf(0, 1, 2, 3), segs.map { it.ordinal })
        }

    @Test
    fun `model api retry closes open thinking segment so next thinking starts a fresh segment`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            manager.reduce(MessageGenerationState.ThinkingLive("before", ModelType.DEFAULT))
            manager.reduce(
                MessageGenerationState.ModelApiRetryScheduled(
                    attempt = 1,
                    maxAttempts = 3,
                    delayMs = 1_000L,
                    modelType = ModelType.DEFAULT,
                ),
            )
            manager.reduce(MessageGenerationState.ThinkingLive("after", ModelType.DEFAULT))

            val segs = manager.messages.getValue(MessageId("assistant")).toTranscriptSegments()
            assertEquals(2, segs.size)
            assertEquals("before", (segs[0] as MessageTranscriptSegment.Thinking).text)
            assertEquals("after", (segs[1] as MessageTranscriptSegment.Thinking).text)
        }

    @Test
    fun `model api retry closes open answer segment so next answer starts a fresh segment`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            manager.reduce(MessageGenerationState.GeneratingText("before", ModelType.DEFAULT))
            manager.reduce(
                MessageGenerationState.ModelApiRetryScheduled(
                    attempt = 1,
                    maxAttempts = 3,
                    delayMs = 1_000L,
                    modelType = ModelType.DEFAULT,
                ),
            )
            manager.reduce(MessageGenerationState.GeneratingText("after", ModelType.DEFAULT))

            val segs = manager.messages.getValue(MessageId("assistant")).toTranscriptSegments()
            assertEquals(2, segs.size)
            assertEquals("before", (segs[0] as MessageTranscriptSegment.AssistantText).text)
            assertEquals("after", (segs[1] as MessageTranscriptSegment.AssistantText).text)
        }

    @Test
    fun `reconcileWithSnapshot merges snapshot telemetry without duplicating event-captured rows`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            manager.reduce(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
            manager.reduce(
                MessageGenerationState.TelemetryCaptured(
                    telemetry = TelemetryTestFixtures.telOpenAi1,
                    modelType = ModelType.DEFAULT,
                ),
            )

            val snapshotFromPort =
                manager.toMessagesState().messages.getValue(MessageId("assistant"))
            val portOnlyRow =
                TelemetryTestFixtures.telAgent2.copy(
                    id =
                        com.browntowndev.enclave.domain.model.telemetry
                            .TurnTelemetryId("tel-port-only"),
                )
            val snapshotWithExtraRow =
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("assistant") to
                                snapshotFromPort.copy(
                                    telemetryRows =
                                        snapshotFromPort.telemetryRows + listOf(portOnlyRow),
                                ),
                        ),
                )

            manager.reconcileWithSnapshot(snapshotWithExtraRow)

            val telemetryRows =
                manager
                    .toMessagesState()
                    .messages
                    .getValue(MessageId("assistant"))
                    .telemetryRows
            assertEquals(2, telemetryRows.size)
            assertEquals(
                listOf(TelemetryTestFixtures.telOpenAi1.id, portOnlyRow.id),
                telemetryRows.map { it.id },
            )
        }

    @Test
    fun `second thinking wave clears thinkingEndTime after interleaved answer tokens`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            manager.reduce(MessageGenerationState.Processing(ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.ThinkingLive("cot1", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.GeneratingText("answer1", ModelType.DEFAULT))

            val acc = manager.messages.getValue(MessageId("assistant"))
            assertTrue(acc.thinkingEndTime != null, "First answer segment should close thinking window")
            assertEquals(MessageState.GENERATING, acc.currentState)

            manager.reduce(MessageGenerationState.ThinkingLive("cot2", ModelType.DEFAULT))

            assertNull(acc.thinkingEndTime, "New CoT wave must reset end time so duration/timer are not stale")
            assertEquals(MessageState.THINKING, acc.currentState)
            assertEquals("cot1\n\ncot2", acc.thinkingRaw.toString())
            assertEquals("answer1", acc.content.toString())
        }

    @Test
    fun `answer stream boundary starts new assistant segment after prior answer text`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            manager.reduce(MessageGenerationState.GeneratingText("Before tools.", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.AnswerStreamBoundary(ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.GeneratingText("After tools.", ModelType.DEFAULT))

            val snapshot = manager.toMessagesState().messages.getValue(MessageId("assistant"))
            assertEquals("Before tools.\n\nAfter tools.", snapshot.content)
            val segs = snapshot.transcriptSegments
            assertEquals(2, segs.size)
            val first = segs[0] as MessageTranscriptSegment.AssistantText
            val second = segs[1] as MessageTranscriptSegment.AssistantText
            assertEquals("Before tools.", first.text)
            assertEquals("After tools.", second.text)
        }

    @Test
    fun `answer stream boundary is ignored before any assistant text exists`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            manager.reduce(MessageGenerationState.AnswerStreamBoundary(ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.GeneratingText("Hello", ModelType.DEFAULT))

            val snapshot = manager.toMessagesState().messages.getValue(MessageId("assistant"))
            assertEquals("Hello", snapshot.content)
            assertEquals(1, snapshot.transcriptSegments.size)
        }

    @Test
    fun `answer stream boundary closes open thinking so the next thought is its own segment`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),
                )

            manager.reduce(MessageGenerationState.ThinkingLive("because", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.AnswerStreamBoundary(ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.ThinkingLive("more", ModelType.DEFAULT))

            val segments =
                manager.messages.getValue(MessageId("assistant")).toTranscriptSegments()
            assertEquals(2, segments.size)
            val first = segments[0] as MessageTranscriptSegment.Thinking
            val second = segments[1] as MessageTranscriptSegment.Thinking
            assertEquals("because", first.text)
            assertEquals("more", second.text)
            assertTrue(first.thinkingEndTime != null)
        }

    @Test
    fun `thinking after answer clears pending answer stream boundary`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            manager.reduce(MessageGenerationState.GeneratingText("First", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.AnswerStreamBoundary(ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.ThinkingLive("more thought", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.GeneratingText("Second", ModelType.DEFAULT))

            val snapshot = manager.toMessagesState().messages.getValue(MessageId("assistant"))
            assertEquals("FirstSecond", snapshot.content)
            assertEquals(3, snapshot.transcriptSegments.size)
        }

    @Test
    fun `interleaved thinking and answer yields ordered transcript segments`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            manager.reduce(MessageGenerationState.Processing(ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.ThinkingLive("a", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.GeneratingText("1", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.ThinkingLive("b", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.GeneratingText("2", ModelType.DEFAULT))

            val segs = manager.messages.getValue(MessageId("assistant")).toTranscriptSegments()
            assertEquals(4, segs.size)
            val t0 = segs[0] as MessageTranscriptSegment.Thinking
            val a1 = segs[1] as MessageTranscriptSegment.AssistantText
            val t2 = segs[2] as MessageTranscriptSegment.Thinking
            val a3 = segs[3] as MessageTranscriptSegment.AssistantText
            assertEquals("a", t0.text)
            assertEquals("1", a1.text)
            assertEquals("b", t2.text)
            assertEquals("2", a3.text)
            assertEquals(0, t0.ordinal)
            assertEquals(3, a3.ordinal)
        }

    @Test
    fun `snapshot keeps active thinking segment open until answer starts`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            val snapshot =
                manager
                    .reduce(MessageGenerationState.ThinkingLive("still thinking", ModelType.DEFAULT))
                    .messages
                    .getValue(MessageId("assistant"))
            val thinking = snapshot.transcriptSegments.single() as MessageTranscriptSegment.Thinking
            val accumulator = manager.messages.getValue(MessageId("assistant"))

            assertEquals(MessageState.THINKING, snapshot.messageState)
            assertNull(thinking.thinkingEndTime)
            assertNull(thinking.thinkingDurationSeconds)
            assertNull(accumulator.thinkingEndTime)
        }

    @Test
    fun `processing event publishes PROCESSING on fresh accumulator`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            val snapshot =
                manager
                    .reduce(MessageGenerationState.Processing(ModelType.DEFAULT))
                    .messages
                    .getValue(MessageId("assistant"))

            assertEquals(MessageState.PROCESSING, snapshot.messageState)
        }

    @Test
    fun `processing event downgrades idle GENERATING without content`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            manager.reduce(MessageGenerationState.Processing(ModelType.DEFAULT))
            val accumulator = manager.messages.getValue(MessageId("assistant"))
            accumulator.currentState = MessageState.GENERATING

            val snapshot =
                manager
                    .reduce(MessageGenerationState.Processing(ModelType.DEFAULT))
                    .messages
                    .getValue(MessageId("assistant"))

            assertEquals(MessageState.PROCESSING, snapshot.messageState)
        }

    @Test
    fun `processing state does not downgrade active thinking`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            manager.reduce(MessageGenerationState.ThinkingLive("hmm", ModelType.DEFAULT))
            val afterProcessing =
                manager
                    .reduce(MessageGenerationState.Processing(ModelType.DEFAULT))
                    .messages
                    .getValue(MessageId("assistant"))

            assertEquals(MessageState.THINKING, afterProcessing.messageState)
            val segment = afterProcessing.transcriptSegments.single() as MessageTranscriptSegment.Thinking
            assertEquals("hmm", segment.text)
        }

    @Test
    fun `crew mode creates distinct assistant messages per model step`() =
        runTest {
            val chatRepository =
                FakeChatPort().apply {
                    assistantMessageIdsByModelType[ModelType.MAIN] = MessageId("main-assistant")
                    assistantMessageIdsByModelType[ModelType.FINAL_SYNTHESIS] = MessageId("final-assistant")
                }

            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.COUNCIL,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("unused"),
                    chatRepository = chatRepository,
                    clock = SystemClock(),)

            val first = manager.reduce(MessageGenerationState.Processing(ModelType.MAIN))
            val second = manager.reduce(MessageGenerationState.Processing(ModelType.FINAL_SYNTHESIS))

            assertTrue(first.messages.containsKey(MessageId("main-assistant")))
            assertTrue(second.messages.containsKey(MessageId("final-assistant")))
            assertEquals(
                1,
                chatRepository.createAssistantMessageCalls.count {
                    it ==
                        FakeChatPort.CreateAssistantMessageCall(
                            chatId = ChatId("chat"),
                            userMessageId = MessageId("user"),
                            modelType = ModelType.MAIN,
                            pipelineStep = PipelineStep.SYNTHESIS,
                        )
                },
            )
            assertEquals(
                1,
                chatRepository.createAssistantMessageCalls.count {
                    it ==
                        FakeChatPort.CreateAssistantMessageCall(
                            chatId = ChatId("chat"),
                            userMessageId = MessageId("user"),
                            modelType = ModelType.FINAL_SYNTHESIS,
                            pipelineStep = PipelineStep.FINAL,
                        )
                },
            )
        }

    @Test
    fun `toMessagesState reuses unchanged message snapshot when another crew message updates`() =
        runTest {
            val chatRepository =
                FakeChatPort().apply {
                    assistantMessageIdsByModelType[ModelType.MAIN] = MessageId("main-assistant")
                }
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.COUNCIL,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("draft-assistant"),
                    chatRepository = chatRepository,
                    clock = SystemClock(),)

            val afterDraftToken =
                manager
                    .reduce(
                        MessageGenerationState.GeneratingText("draft", ModelType.DRAFT_ONE),
                    ).messages
                    .getValue(MessageId("draft-assistant"))
            val afterMainFirstToken =
                manager
                    .reduce(
                        MessageGenerationState.GeneratingText("main", ModelType.MAIN),
                    ).messages
                    .getValue(MessageId("draft-assistant"))
            val afterMainSecondToken =
                manager
                    .reduce(
                        MessageGenerationState.GeneratingText(" update", ModelType.MAIN),
                    ).messages
                    .getValue(MessageId("draft-assistant"))

            assertSame(afterDraftToken, afterMainFirstToken)
            assertSame(afterMainFirstToken, afterMainSecondToken)
        }

    @Test
    fun `telemetry capture invalidates cached message snapshot`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            val beforeTelemetry =
                manager
                    .reduce(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
                    .messages
                    .getValue(MessageId("assistant"))

            val afterFirstTelemetry =
                manager
                    .reduce(
                        MessageGenerationState.TelemetryCaptured(
                            telemetry = TelemetryTestFixtures.telOpenAi1,
                            modelType = ModelType.DEFAULT,
                        ),
                    ).messages
                    .getValue(MessageId("assistant"))
            val afterSecondTelemetry =
                manager
                    .reduce(
                        MessageGenerationState.TelemetryCaptured(
                            telemetry = TelemetryTestFixtures.telAgent2,
                            modelType = ModelType.DEFAULT,
                        ),
                    ).messages
                    .getValue(MessageId("assistant"))

            assertTrue(beforeTelemetry.telemetryRows.isEmpty())
            assertEquals(listOf(TelemetryTestFixtures.telOpenAi1), afterFirstTelemetry.telemetryRows)
            assertEquals(
                listOf(TelemetryTestFixtures.telOpenAi1, TelemetryTestFixtures.telAgent2),
                afterSecondTelemetry.telemetryRows,
            )
        }

    @Test
    fun `failed busy state records typed classification without baking copy`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            val result =
                manager.reduce(
                    MessageGenerationState.Failed(
                        error = InferenceBusyException(),
                        modelType = ModelType.DEFAULT,
                    ),
                )

            val snapshot = result.messages.getValue(MessageId("assistant"))
            assertEquals(ChatInferenceErrorCategory.BUSY, snapshot.failureErrorCategory)
            assertEquals(ChatInferenceFailureKind.BUSY, snapshot.failureKind)
            assertFalse(snapshot.content.contains("in progress"))
            assertTrue(
                snapshot.transcriptSegments
                    .filterIsInstance<MessageTranscriptSegment.AssistantText>()
                    .none { it.text.contains("in progress") },
            )
            assertEquals(MessageState.COMPLETE, snapshot.messageState)
        }

    @Test
    fun `failed state records typed classification and keeps partial content clean`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            val result =
                manager.reduce(
                    MessageGenerationState.Failed(
                        error = ProvidedInferenceException.StreamEndedUnexpectedly(),
                        modelType = ModelType.DEFAULT,
                    ),
                )

            val snapshot = result.messages.getValue(MessageId("assistant"))
            assertFalse(snapshot.content.contains("temporarily unavailable"))
            assertEquals(ChatInferenceErrorCategory.TRANSPORT_FAILURE, snapshot.failureErrorCategory)
            assertEquals(ChatInferenceFailureKind.TRANSPORT_FAILURE, snapshot.failureKind)
            assertEquals(MessageState.COMPLETE, snapshot.messageState)
        }

    @Test
    fun `failed rate limited exception records typed classification without provider detail`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),
                )

            val result =
                manager.reduce(
                    MessageGenerationState.Failed(
                        error = ProvidedInferenceException.RateLimited(),
                        modelType = ModelType.DEFAULT,
                    ),
                )

            val snapshot = result.messages.getValue(MessageId("assistant"))
            assertEquals(ChatInferenceErrorCategory.RATE_LIMITED, snapshot.failureErrorCategory)
            assertEquals(ChatInferenceFailureKind.RATE_LIMITED, snapshot.failureKind)
            assertEquals("", snapshot.content)
            assertEquals(MessageState.COMPLETE, snapshot.messageState)
        }

    @Test
    fun `failed compaction ceiling sets prompt too large category on snapshot`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),
                )

            val result =
                manager.reduce(
                    MessageGenerationState.Failed(
                        error = AgentFailureException(ChatInferenceFailureKind.PROMPT_TOO_LARGE, "too large"),
                        modelType = ModelType.DEFAULT,
                    ),
                )

            val snapshot = result.messages.getValue(MessageId("assistant"))
            assertEquals(ChatInferenceErrorCategory.PROMPT_TOO_LARGE, snapshot.failureErrorCategory)
            assertEquals(ChatInferenceFailureKind.PROMPT_TOO_LARGE, snapshot.failureKind)
            assertFalse(snapshot.content.contains("too large for this model"))
        }

    @Test
    fun `blocked state records TOOL_BLOCKED and writes no error text to content`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),
                )

            val result =
                manager.reduce(
                    MessageGenerationState.Blocked(reason = "policy_denied", modelType = ModelType.DEFAULT),
                )

            val snapshot = result.messages.getValue(MessageId("assistant"))
            assertEquals(ChatInferenceFailureKind.TOOL_BLOCKED, snapshot.failureKind)
            assertEquals("", snapshot.content)
        }

    @Test
    fun `failed state without recognized error classifies UNKNOWN with correlation id and bakes nothing`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),
                )

            val result =
                manager.reduce(
                    MessageGenerationState.Failed(
                        error = RuntimeException("raw internal detail"),
                        modelType = ModelType.DEFAULT,
                    ),
                )

            val snapshot = result.messages.getValue(MessageId("assistant"))
            assertEquals(ChatInferenceErrorCategory.GENERIC, snapshot.failureErrorCategory)
            assertEquals(ChatInferenceFailureKind.UNKNOWN, snapshot.failureKind)
            val correlationId = requireNotNull(snapshot.failureCorrelationId) { "Expected correlationId" }
            val pattern = Regex("^[${CorrelationIdGenerator.ALPHABET}]{4}-[${CorrelationIdGenerator.ALPHABET}]{4}$")
            assertTrue(pattern.matches(correlationId), "Unexpected correlationId: $correlationId")
            assertEquals("", snapshot.content)
        }

    @Test
    fun `failed state after partial generation keeps only the partial content`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),
                )

            manager.reduce(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            val result =
                manager.reduce(
                    MessageGenerationState.Failed(
                        error = RuntimeException(),
                        modelType = ModelType.DEFAULT,
                    ),
                )

            val snapshot = result.messages.getValue(MessageId("assistant"))
            assertEquals("partial answer", snapshot.content)
            assertEquals(ChatInferenceFailureKind.UNKNOWN, snapshot.failureKind)
            assertTrue(
                snapshot.transcriptSegments
                    .filterIsInstance<MessageTranscriptSegment.AssistantText>()
                    .all { it.text == "partial answer" },
            )
        }

    @Test
    fun `markWebSearchSourcesExtracted updates extracted flag on accumulator sources`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            val source1 =
                WebSearchSource(
                    messageId = MessageId("assistant"),
                    title = "Source 1",
                    url = "https://example.com/page1",
                    content = "Content 1",
                    score = 0.9,
                    extracted = false,
                )
            val source2 =
                WebSearchSource(
                    messageId = MessageId("assistant"),
                    title = "Source 2",
                    url = "https://example.com/page2",
                    content = "Content 2",
                    score = 0.8,
                    extracted = false,
                )

            manager.reduce(MessageGenerationState.MediaAttached(listOf(source1.url, source2.url), modelType = ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.WebSearchSourcesAttached(listOf(source1, source2), ModelType.DEFAULT))

            // Before marking, both should have extracted=false
            val snapshotBefore = manager.toMessagesState().messages.getValue(MessageId("assistant"))
            assertFalse(snapshotBefore.webSearchSources[0].extracted)
            assertFalse(snapshotBefore.webSearchSources[1].extracted)

            // Mark source1 as extracted
            manager.markWebSearchSourcesExtracted(listOf("https://example.com/page1"))

            val snapshotAfter = manager.toMessagesState().messages.getValue(MessageId("assistant"))
            assertTrue(
                snapshotAfter.webSearchSources.first { it.url == "https://example.com/page1" }.extracted,
                "Marked source should have extracted=true",
            )
            assertFalse(
                snapshotAfter.webSearchSources.first { it.url == "https://example.com/page2" }.extracted,
                "Unmarked source should still have extracted=false",
            )
        }

    @Test
    fun `ArtifactsAttached upgrades placeholder with same title when final payload arrives`() =
        runTest {
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = FakeChatPort(),
                    clock = SystemClock(),)

            val placeholder =
                ArtifactGenerationRequest(
                    artifactId = "artifact-covenant",
                    title = "Covenant",
                    content = "",
                    targetFormat = MimeType.PDF,
                )
            val full =
                ArtifactGenerationRequest(
                    artifactId = "artifact-covenant",
                    title = "Covenant",
                    content = """{"version":"1.0"}""",
                    targetFormat = MimeType.PDF,
                )

            manager.reduce(MessageGenerationState.ArtifactsAttached(listOf(placeholder), ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.ArtifactsAttached(listOf(full), ModelType.DEFAULT))

            val snapshot = manager.toMessagesState().messages.getValue(MessageId("assistant"))
            assertEquals(1, snapshot.artifacts.size)
            assertEquals(full.content, snapshot.artifacts.first().content)
        }

    private fun toolCallManager() =
        ChatGenerationAccumulatorManager(
            mode = Mode.DEFAULT,
            chatId = ChatId("chat"),
            userMessageId = MessageId("user"),
            defaultAssistantMessageId = MessageId("assistant"),
            chatRepository = FakeChatPort(),
            clock = SystemClock(),
        )

    private fun toolCall(
        callId: String,
        name: String,
        argumentsJson: String = "{}",
    ) = AgentToolCall(callId = callId, name = name, argumentsJson = argumentsJson)

    private fun finished(
        callId: String,
        toolName: String,
        resultJson: String = "{}",
        softFailure: Boolean = false,
        truncated: Boolean = false,
        durationMs: Long? = null,
    ) =
        MessageGenerationState.ToolCallFinished(
            callId = callId,
            toolName = toolName,
            resultJson = resultJson,
            softFailure = softFailure,
            truncated = truncated,
            durationMs = durationMs,
            modelType = ModelType.DEFAULT,
        )

    @Test
    fun `interleaved thinking batch text batch text yields five ordered segments`() =
        runTest {
            val manager = toolCallManager()

            manager.reduce(MessageGenerationState.ThinkingLive("think", ModelType.DEFAULT))
            manager.reduce(
                MessageGenerationState.ToolCallsStarted(
                    listOf(toolCall("c1", "web_search"), toolCall("c2", "web_extract")),
                    ModelType.DEFAULT,
                ),
            )
            manager.reduce(finished("c1", "web_search", durationMs = 12L))
            manager.reduce(finished("c2", "web_extract", durationMs = 34L))
            manager.reduce(MessageGenerationState.GeneratingText("mid", ModelType.DEFAULT))
            manager.reduce(
                MessageGenerationState.ToolCallsStarted(listOf(toolCall("c3", "generate_image")), ModelType.DEFAULT),
            )
            manager.reduce(finished("c3", "generate_image"))
            manager.reduce(MessageGenerationState.GeneratingText("end", ModelType.DEFAULT))

            val segs = manager.messages.getValue(MessageId("assistant")).toTranscriptSegments()
            assertEquals(5, segs.size)
            assertEquals(listOf(0, 1, 2, 3, 4), segs.map { it.ordinal })
            val thinking = segs[0] as MessageTranscriptSegment.Thinking
            assertEquals("think", thinking.text)
            assertTrue(thinking.thinkingEndTime != null, "batch start closes open thinking")
            val batch = segs[1] as MessageTranscriptSegment.ToolCalls
            assertEquals(listOf("c1", "c2"), batch.calls.map { it.callId })
            assertEquals(
                listOf(ToolCallStatus.COMPLETED, ToolCallStatus.COMPLETED),
                batch.calls.map { it.status },
            )
            assertEquals(listOf(12L, 34L), batch.calls.map { it.durationMs })
            assertEquals("mid", (segs[2] as MessageTranscriptSegment.AssistantText).text)
            val single = segs[3] as MessageTranscriptSegment.ToolCalls
            assertEquals(listOf("c3"), single.calls.map { it.callId })
            assertEquals("end", (segs[4] as MessageTranscriptSegment.AssistantText).text)
        }

    @Test
    fun `soft failed tool call lands FAILED with failure message and later segments accumulate`() =
        runTest {
            val manager = toolCallManager()

            manager.reduce(
                MessageGenerationState.ToolCallsStarted(listOf(toolCall("c1", "web_search")), ModelType.DEFAULT),
            )
            manager.reduce(
                finished(
                    "c1",
                    "web_search",
                    resultJson = """{"error":"network_unavailable","message":"No internet access."}""",
                    softFailure = true,
                ),
            )
            manager.reduce(MessageGenerationState.GeneratingText("after", ModelType.DEFAULT))

            val segs = manager.messages.getValue(MessageId("assistant")).toTranscriptSegments()
            assertEquals(2, segs.size)
            val record = (segs[0] as MessageTranscriptSegment.ToolCalls).calls.single()
            assertEquals(ToolCallStatus.FAILED, record.status)
            assertEquals("network_unavailable", record.failureMessage)
            assertEquals("after", (segs[1] as MessageTranscriptSegment.AssistantText).text)
        }

    // Record-landing pins (ENC-1195 R3 / ENC-1215): the four families whose
    // dispatch paths stamp duration in RustLoopToolDispatchDurationTest
    // land ToolCallRecords with the same outcome/duration semantics here.
    // Each test pins the family result shape through the landed record:
    // resultJson preserved verbatim, plus failureMessage extraction on
    // soft fails (the accumulator mechanism itself is pinned by the
    // generic soft-fail tests above).

    @Test
    fun `cac gate soft fail lands FAILED record with duration`() =
        runTest {
            val manager = toolCallManager()

            manager.reduce(
                MessageGenerationState.ToolCallsStarted(
                    listOf(toolCall("c1", "run_command", """{"command":"ls"}""")),
                    ModelType.DEFAULT,
                ),
            )
            val cacResultJson =
                """{"error":"no_active_coding_session",""" +
                    """"message":"No active coding session for this chat. Call start_coding_session first."}"""
            manager.reduce(
                finished(
                    "c1",
                    "run_command",
                    resultJson = cacResultJson,
                    softFailure = true,
                    durationMs = 5L,
                ),
            )

            val record =
                (manager.messages.getValue(MessageId("assistant")).toTranscriptSegments().single()
                    as MessageTranscriptSegment.ToolCalls).calls.single()
            assertEquals("run_command", record.toolName)
            assertEquals(ToolCallStatus.FAILED, record.status)
            assertEquals("no_active_coding_session", record.failureMessage)
            assertEquals(cacResultJson, record.resultJson)
            assertEquals(5L, record.durationMs)
        }

    @Test
    fun `tool discovery lands COMPLETED record with duration`() =
        runTest {
            val manager = toolCallManager()

            manager.reduce(
                MessageGenerationState.ToolCallsStarted(
                    listOf(toolCall("c1", "tool_discovery_tool", """{"query":"generate image"}""")),
                    ModelType.DEFAULT,
                ),
            )
            val discoveryResultJson =
                """{"status":"ok","query":"generate image",""" +
                    """"activated_tools":["generate_image"],"already_active_tools":[],"tools":[]}"""
            manager.reduce(
                finished(
                    "c1",
                    "tool_discovery_tool",
                    resultJson = discoveryResultJson,
                    durationMs = 9L,
                ),
            )

            val record =
                (manager.messages.getValue(MessageId("assistant")).toTranscriptSegments().single()
                    as MessageTranscriptSegment.ToolCalls).calls.single()
            assertEquals("tool_discovery_tool", record.toolName)
            assertEquals(ToolCallStatus.COMPLETED, record.status)
            assertNull(record.failureMessage)
            assertEquals(discoveryResultJson, record.resultJson)
            assertEquals(9L, record.durationMs)
        }

    @Test
    fun `read context reference lands COMPLETED record with duration`() =
        runTest {
            val manager = toolCallManager()

            manager.reduce(
                MessageGenerationState.ToolCallsStarted(
                    listOf(toolCall("c1", "read_context_reference", """{"reference_id":"ref-1"}""")),
                    ModelType.DEFAULT,
                ),
            )
            // The dispatcher returns the referenced content verbatim (plain
            // text, not JSON); landing keeps it whole as a completed call.
            manager.reduce(
                finished(
                    "c1",
                    "read_context_reference",
                    resultJson = "context-content-ref-1",
                    durationMs = 3L,
                ),
            )

            val record =
                (manager.messages.getValue(MessageId("assistant")).toTranscriptSegments().single()
                    as MessageTranscriptSegment.ToolCalls).calls.single()
            assertEquals("read_context_reference", record.toolName)
            assertEquals(ToolCallStatus.COMPLETED, record.status)
            assertEquals("context-content-ref-1", record.resultJson)
            assertEquals(3L, record.durationMs)
        }

    @Test
    fun `offline soft fail lands FAILED record with duration`() =
        runTest {
            val manager = toolCallManager()

            manager.reduce(
                MessageGenerationState.ToolCallsStarted(
                    listOf(toolCall("c1", "web_search", """{"query":"cats"}""")),
                    ModelType.DEFAULT,
                ),
            )
            val offlineResultJson =
                """{"error":"network_unavailable",""" +
                    """"message":"No internet access. Web search and X tools are currently disabled."}"""
            manager.reduce(
                finished(
                    "c1",
                    "web_search",
                    resultJson = offlineResultJson,
                    softFailure = true,
                    durationMs = 1L,
                ),
            )

            val record =
                (manager.messages.getValue(MessageId("assistant")).toTranscriptSegments().single()
                    as MessageTranscriptSegment.ToolCalls).calls.single()
            assertEquals("web_search", record.toolName)
            assertEquals(ToolCallStatus.FAILED, record.status)
            assertEquals("network_unavailable", record.failureMessage)
            assertEquals(offlineResultJson, record.resultJson)
            assertEquals(1L, record.durationMs)
        }

    @Test
    fun `tool arguments at cap stay whole and over cap truncate with flag`() =
        runTest {
            val manager = toolCallManager()
            val atCap = "a".repeat(8192)
            val overCap = "b".repeat(8193)

            manager.reduce(
                MessageGenerationState.ToolCallsStarted(
                    listOf(
                        toolCall("c1", "web_search", atCap),
                        toolCall("c2", "web_search", overCap),
                    ),
                    ModelType.DEFAULT,
                ),
            )

            val calls =
                (manager.messages.getValue(MessageId("assistant")).toTranscriptSegments().single()
                    as MessageTranscriptSegment.ToolCalls).calls
            assertEquals(8192, calls[0].argumentsJson.length)
            assertFalse(calls[0].argumentsTruncated)
            assertEquals(8192, calls[1].argumentsJson.length)
            assertTrue(calls[1].argumentsTruncated)
        }

    @Test
    fun `over cap result keeps summary and detail whole with resultTruncated`() =
        runTest {
            val manager = toolCallManager()
            val resultJson =
                """{"results":[{"title":"A","url":"https://example.com/a","content":"x"},""" +
                    """{"title":"B","url":"https://example.com/b","content":"y"}],""" +
                    """"padding":"${"p".repeat(9000)}"}"""

            manager.reduce(
                MessageGenerationState.ToolCallsStarted(
                    listOf(toolCall("c1", "web_search", """{"query":"cats"}""")),
                    ModelType.DEFAULT,
                ),
            )
            manager.reduce(finished("c1", "web_search", resultJson = resultJson))

            val record =
                (manager.messages.getValue(MessageId("assistant")).toTranscriptSegments().single()
                    as MessageTranscriptSegment.ToolCalls).calls.single()
            assertEquals(8192, record.resultJson?.length)
            assertTrue(record.resultTruncated)
            assertTrue(record.summary?.contains("2 results") == true, record.summary)
            assertTrue(record.detailJson?.contains("https://example.com/a") == true, record.detailJson)
            assertTrue(record.detailJson?.contains("https://example.com/b") == true, record.detailJson)
        }

    @Test
    fun `tool wave survives model api retry`() =
        runTest {
            val manager = toolCallManager()

            manager.reduce(MessageGenerationState.ThinkingLive("wave1", ModelType.DEFAULT))
            manager.reduce(
                MessageGenerationState.ToolCallsStarted(listOf(toolCall("c1", "web_search")), ModelType.DEFAULT),
            )
            manager.reduce(finished("c1", "web_search"))
            manager.reduce(
                MessageGenerationState.ModelApiRetryScheduled(
                    attempt = 1,
                    maxAttempts = 3,
                    delayMs = 1_000L,
                    modelType = ModelType.DEFAULT,
                ),
            )
            manager.reduce(MessageGenerationState.ThinkingLive("wave2", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.GeneratingText("text2", ModelType.DEFAULT))

            val segs = manager.messages.getValue(MessageId("assistant")).toTranscriptSegments()
            assertEquals(4, segs.size)
            assertEquals("wave1", (segs[0] as MessageTranscriptSegment.Thinking).text)
            val batch = segs[1] as MessageTranscriptSegment.ToolCalls
            assertEquals(ToolCallStatus.COMPLETED, batch.calls.single().status)
            assertEquals("wave2", (segs[2] as MessageTranscriptSegment.Thinking).text)
            assertEquals("text2", (segs[3] as MessageTranscriptSegment.AssistantText).text)
            assertEquals(listOf(0, 1, 2, 3), segs.map { it.ordinal })
        }

    @Test
    fun `adjacent tool batches never merge`() =
        runTest {
            val manager = toolCallManager()

            manager.reduce(
                MessageGenerationState.ToolCallsStarted(listOf(toolCall("c1", "web_search")), ModelType.DEFAULT),
            )
            manager.reduce(finished("c1", "web_search"))
            manager.reduce(
                MessageGenerationState.ToolCallsStarted(listOf(toolCall("c2", "web_search")), ModelType.DEFAULT),
            )
            manager.reduce(finished("c2", "web_search"))

            val segs = manager.messages.getValue(MessageId("assistant")).toTranscriptSegments()
            assertEquals(2, segs.size)
            val batches = segs.filterIsInstance<MessageTranscriptSegment.ToolCalls>()
            assertEquals(2, batches.size)
            assertEquals(listOf("c1"), batches[0].calls.map { it.callId })
            assertEquals(listOf("c2"), batches[1].calls.map { it.callId })
        }

    @Test
    fun `tool calls segments survive snapshot build and restore`() =
        runTest {
            val manager = toolCallManager()

            manager.reduce(MessageGenerationState.ThinkingLive("think", ModelType.DEFAULT))
            manager.reduce(
                MessageGenerationState.ToolCallsStarted(
                    listOf(toolCall("c1", "web_search", """{"query":"cats"}""")),
                    ModelType.DEFAULT,
                ),
            )
            manager.reduce(finished("c1", "web_search", resultJson = """{"results":[]}""", durationMs = 7L))
            manager.reduce(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))

            val snapshot = manager.toMessagesState().messages.getValue(MessageId("assistant"))
            val restored = toolCallManager()
            restored.reconcileWithSnapshot(AccumulatedMessages(messages = mapOf(MessageId("assistant") to snapshot)))

            val segs = restored.messages.getValue(MessageId("assistant")).toTranscriptSegments()
            assertEquals(snapshot.transcriptSegments, segs)
            val batch = segs.filterIsInstance<MessageTranscriptSegment.ToolCalls>().single()
            assertEquals(ToolCallStatus.COMPLETED, batch.calls.single().status)
            assertEquals(7L, batch.calls.single().durationMs)
        }

    @Test
    fun `started call with no finish is interrupted when the turn fails`() =
        runTest {
            val manager = toolCallManager()

            manager.reduce(
                MessageGenerationState.ToolCallsStarted(listOf(toolCall("c1", "web_search")), ModelType.DEFAULT),
            )
            manager.reduce(MessageGenerationState.Failed(IllegalStateException("boom"), ModelType.DEFAULT))

            val record =
                (manager.messages.getValue(MessageId("assistant")).toTranscriptSegments().single()
                    as MessageTranscriptSegment.ToolCalls).calls.single()
            assertEquals(ToolCallStatus.INTERRUPTED, record.status)
            assertTrue(record.failureMessage != null, record.failureMessage)
        }

    @Test
    fun `started call with no finish is interrupted at a retry boundary`() =
        runTest {
            val manager = toolCallManager()

            manager.reduce(
                MessageGenerationState.ToolCallsStarted(listOf(toolCall("c1", "web_search")), ModelType.DEFAULT),
            )
            manager.reduce(
                MessageGenerationState.ModelApiRetryScheduled(
                    attempt = 1,
                    maxAttempts = 3,
                    delayMs = 1_000L,
                    modelType = ModelType.DEFAULT,
                ),
            )

            val record =
                (manager.messages.getValue(MessageId("assistant")).toTranscriptSegments().single()
                    as MessageTranscriptSegment.ToolCalls).calls.single()
            assertEquals(ToolCallStatus.INTERRUPTED, record.status)
        }

    @Test
    fun `started call with no finish is cancelled when the turn is blocked`() =
        runTest {
            val manager = toolCallManager()

            manager.reduce(
                MessageGenerationState.ToolCallsStarted(listOf(toolCall("c1", "web_search")), ModelType.DEFAULT),
            )
            manager.reduce(MessageGenerationState.Blocked(reason = "blocked", modelType = ModelType.DEFAULT))

            val record =
                (manager.messages.getValue(MessageId("assistant")).toTranscriptSegments().single()
                    as MessageTranscriptSegment.ToolCalls).calls.single()
            assertEquals(ToolCallStatus.CANCELLED, record.status)
        }

    @Test
    fun `throwing summarizer degrades to generic and completes the call`() {
        val accumulator =
            MessageAccumulator(
                messageId = MessageId("assistant"),
                modelType = ModelType.DEFAULT,
                clock = SystemClock(),
                summarizeToolResult = { _, _, _, _ -> throw IllegalStateException("summarizer exploded") },
            )

        accumulator.appendToolCallsStarted(listOf(toolCall("c1", "web_search", """{"query":"cats"}""")))
        accumulator.finishToolCall("c1", "web_search", """{"results":[]}""", false, false, 5L)

        val record =
            accumulator.toTranscriptSegments().filterIsInstance<MessageTranscriptSegment.ToolCalls>().single().calls.single()
        assertEquals(ToolCallStatus.COMPLETED, record.status)
        assertTrue(record.summary?.contains("cats") == true, record.summary)
    }
}
