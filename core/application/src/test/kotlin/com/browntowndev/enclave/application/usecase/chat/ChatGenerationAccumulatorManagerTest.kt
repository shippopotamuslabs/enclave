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
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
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

            manager.reduce(MessageGenerationState.Processing(ModelType.FAST))
            manager.reduce(MessageGenerationState.ThinkingLive("thinking", ModelType.FAST))
            val result = manager.reduce(MessageGenerationState.GeneratingText("answer", ModelType.FAST))
            manager.reduce(MessageGenerationState.Finished(ModelType.FAST))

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

            manager.reduce(MessageGenerationState.GeneratingText("partial doc", ModelType.FAST))
            val cleared =
                manager.reduce(
                    MessageGenerationState.ModelApiRetryScheduled(
                        attempt = 1,
                        maxAttempts = 3,
                        delayMs = 1_000L,
                        modelType = ModelType.FAST,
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

            manager.reduce(MessageGenerationState.GeneratingText("partial", ModelType.FAST))
            manager.reduce(
                MessageGenerationState.TelemetryCaptured(
                    telemetry = TelemetryTestFixtures.telOpenAi1,
                    modelType = ModelType.FAST,
                ),
            )
            val cleared =
                manager.reduce(
                    MessageGenerationState.ModelApiRetryScheduled(
                        attempt = 1,
                        maxAttempts = 3,
                        delayMs = 1_000L,
                        modelType = ModelType.FAST,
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

            manager.reduce(MessageGenerationState.ThinkingLive("wave1", ModelType.FAST))
            manager.reduce(MessageGenerationState.GeneratingText("text1", ModelType.FAST))
            manager.reduce(
                MessageGenerationState.ModelApiRetryScheduled(
                    attempt = 1,
                    maxAttempts = 3,
                    delayMs = 1_000L,
                    modelType = ModelType.FAST,
                ),
            )
            manager.reduce(MessageGenerationState.ThinkingLive("wave2", ModelType.FAST))
            manager.reduce(MessageGenerationState.GeneratingText("text2", ModelType.FAST))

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

            manager.reduce(MessageGenerationState.ThinkingLive("before", ModelType.FAST))
            manager.reduce(
                MessageGenerationState.ModelApiRetryScheduled(
                    attempt = 1,
                    maxAttempts = 3,
                    delayMs = 1_000L,
                    modelType = ModelType.FAST,
                ),
            )
            manager.reduce(MessageGenerationState.ThinkingLive("after", ModelType.FAST))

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

            manager.reduce(MessageGenerationState.GeneratingText("before", ModelType.FAST))
            manager.reduce(
                MessageGenerationState.ModelApiRetryScheduled(
                    attempt = 1,
                    maxAttempts = 3,
                    delayMs = 1_000L,
                    modelType = ModelType.FAST,
                ),
            )
            manager.reduce(MessageGenerationState.GeneratingText("after", ModelType.FAST))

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

            manager.reduce(MessageGenerationState.GeneratingText("answer", ModelType.FAST))
            manager.reduce(
                MessageGenerationState.TelemetryCaptured(
                    telemetry = TelemetryTestFixtures.telOpenAi1,
                    modelType = ModelType.FAST,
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

            manager.reduce(MessageGenerationState.Processing(ModelType.FAST))
            manager.reduce(MessageGenerationState.ThinkingLive("cot1", ModelType.FAST))
            manager.reduce(MessageGenerationState.GeneratingText("answer1", ModelType.FAST))

            val acc = manager.messages.getValue(MessageId("assistant"))
            assertTrue(acc.thinkingEndTime != null, "First answer segment should close thinking window")
            assertEquals(MessageState.GENERATING, acc.currentState)

            manager.reduce(MessageGenerationState.ThinkingLive("cot2", ModelType.FAST))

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

            manager.reduce(MessageGenerationState.GeneratingText("Before tools.", ModelType.FAST))
            manager.reduce(MessageGenerationState.AnswerStreamBoundary(ModelType.FAST))
            manager.reduce(MessageGenerationState.GeneratingText("After tools.", ModelType.FAST))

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

            manager.reduce(MessageGenerationState.AnswerStreamBoundary(ModelType.FAST))
            manager.reduce(MessageGenerationState.GeneratingText("Hello", ModelType.FAST))

            val snapshot = manager.toMessagesState().messages.getValue(MessageId("assistant"))
            assertEquals("Hello", snapshot.content)
            assertEquals(1, snapshot.transcriptSegments.size)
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

            manager.reduce(MessageGenerationState.GeneratingText("First", ModelType.FAST))
            manager.reduce(MessageGenerationState.AnswerStreamBoundary(ModelType.FAST))
            manager.reduce(MessageGenerationState.ThinkingLive("more thought", ModelType.FAST))
            manager.reduce(MessageGenerationState.GeneratingText("Second", ModelType.FAST))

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

            manager.reduce(MessageGenerationState.Processing(ModelType.FAST))
            manager.reduce(MessageGenerationState.ThinkingLive("a", ModelType.FAST))
            manager.reduce(MessageGenerationState.GeneratingText("1", ModelType.FAST))
            manager.reduce(MessageGenerationState.ThinkingLive("b", ModelType.FAST))
            manager.reduce(MessageGenerationState.GeneratingText("2", ModelType.FAST))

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
                    .reduce(MessageGenerationState.ThinkingLive("still thinking", ModelType.FAST))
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
                    .reduce(MessageGenerationState.Processing(ModelType.FAST))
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

            manager.reduce(MessageGenerationState.Processing(ModelType.FAST))
            val accumulator = manager.messages.getValue(MessageId("assistant"))
            accumulator.currentState = MessageState.GENERATING

            val snapshot =
                manager
                    .reduce(MessageGenerationState.Processing(ModelType.FAST))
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

            manager.reduce(MessageGenerationState.ThinkingLive("hmm", ModelType.FAST))
            val afterProcessing =
                manager
                    .reduce(MessageGenerationState.Processing(ModelType.FAST))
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
                    .reduce(MessageGenerationState.GeneratingText("answer", ModelType.FAST))
                    .messages
                    .getValue(MessageId("assistant"))

            val afterFirstTelemetry =
                manager
                    .reduce(
                        MessageGenerationState.TelemetryCaptured(
                            telemetry = TelemetryTestFixtures.telOpenAi1,
                            modelType = ModelType.FAST,
                        ),
                    ).messages
                    .getValue(MessageId("assistant"))
            val afterSecondTelemetry =
                manager
                    .reduce(
                        MessageGenerationState.TelemetryCaptured(
                            telemetry = TelemetryTestFixtures.telAgent2,
                            modelType = ModelType.FAST,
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
                        modelType = ModelType.FAST,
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

            manager.reduce(MessageGenerationState.MediaAttached(listOf(source1.url, source2.url), modelType = ModelType.FAST))
            manager.reduce(MessageGenerationState.WebSearchSourcesAttached(listOf(source1, source2), ModelType.FAST))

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

            manager.reduce(MessageGenerationState.ArtifactsAttached(listOf(placeholder), ModelType.FAST))
            manager.reduce(MessageGenerationState.ArtifactsAttached(listOf(full), ModelType.FAST))

            val snapshot = manager.toMessagesState().messages.getValue(MessageId("assistant"))
            assertEquals(1, snapshot.artifacts.size)
            assertEquals(full.content, snapshot.artifacts.first().content)
        }
}
