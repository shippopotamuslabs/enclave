package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.application.usecase.chat.ModelDisplayNameResult
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChatMessageUiMapperTranscriptTest {
    private val mapper = ChatMessageUiMapper()
    private val displayNames = emptyMap<ModelType, ModelDisplayNameResult>()

    @Test
    fun `empty generating state maps to processing indicator`() {
        val message =
            assistantMessage(
                state = MessageState.GENERATING,
                transcript = emptyList(),
            )

        val ui = mapper.map(message, displayNames)

        assertTrue(ui.indicatorState is IndicatorState.Processing)
    }

    @Test
    fun `open thinking segment streams while message state is processing`() {
        val message =
            assistantMessage(
                state = MessageState.PROCESSING,
                transcript =
                    listOf(
                        MessageTranscriptSegment.Thinking(
                            ordinal = 0,
                            text = "planning",
                            thinkingStartTime = 1L,
                        ),
                    ),
            )

        val ui = mapper.map(message, displayNames)
        val block = ui.transcriptSegments.single() as TranscriptSegmentUi.ThinkingBlock

        assertTrue(block.isStreaming)
        // The live header ticker bases its elapsed on this start (ENC-1482).
        assertEquals(1L, block.thinkingStartTimeMs)
        assertTrue(ui.indicatorState is IndicatorState.Thinking)
    }

    @Test
    fun `closed thinking segment does not stream`() {
        val message =
            assistantMessage(
                state = MessageState.GENERATING,
                transcript =
                    listOf(
                        MessageTranscriptSegment.Thinking(
                            ordinal = 0,
                            text = "done",
                            thinkingStartTime = 1L,
                            thinkingEndTime = 2L,
                            thinkingDurationSeconds = 1L,
                        ),
                        MessageTranscriptSegment.AssistantText(ordinal = 1, text = "answer"),
                    ),
            )

        val ui = mapper.map(message, displayNames)
        val block = ui.transcriptSegments.first() as TranscriptSegmentUi.ThinkingBlock

        assertEquals(false, block.isStreaming)
    }

    @Test
    fun `tool calls segment is skipped and neighbor ordinals are unchanged`() {
        val message =
            assistantMessage(
                state = MessageState.COMPLETE,
                transcript =
                    listOf(
                        MessageTranscriptSegment.Thinking(
                            ordinal = 0,
                            text = "planning",
                            thinkingStartTime = 1L,
                            thinkingEndTime = 2L,
                            thinkingDurationSeconds = 1L,
                        ),
                        MessageTranscriptSegment.ToolCalls(
                            ordinal = 1,
                            calls =
                                listOf(
                                    ToolCallRecord(
                                        callId = "c1",
                                        toolName = "web_search",
                                        status = ToolCallStatus.COMPLETED,
                                    ),
                                ),
                        ),
                        MessageTranscriptSegment.AssistantText(ordinal = 2, text = "answer"),
                    ),
            )

        val ui = mapper.map(message, displayNames)

        assertEquals(3, ui.transcriptSegments.size)
        assertEquals(0, (ui.transcriptSegments[0] as TranscriptSegmentUi.ThinkingBlock).ordinal)
        val wave = ui.transcriptSegments[1] as TranscriptSegmentUi.ToolCallsRow
        assertEquals(1, wave.ordinal)
        assertEquals("Performed 1 tool call", wave.label)
        assertEquals(1, wave.calls.size)
        assertEquals(2, (ui.transcriptSegments[2] as TranscriptSegmentUi.AnswerBlock).ordinal)
    }

    @Test
    fun `user steer segment maps to verbatim UserSteer ui in place`() {
        val message =
            assistantMessage(
                state = MessageState.COMPLETE,
                transcript =
                    listOf(
                        MessageTranscriptSegment.AssistantText(ordinal = 0, text = "first part"),
                        MessageTranscriptSegment.UserSteer(ordinal = 1, verbatim = "use rust instead"),
                        MessageTranscriptSegment.AssistantText(ordinal = 2, text = "second part"),
                    ),
            )

        val ui = mapper.map(message, displayNames)

        assertEquals(3, ui.transcriptSegments.size)
        assertEquals(
            TranscriptSegmentUi.UserSteer(ordinal = 1, verbatim = "use rust instead"),
            ui.transcriptSegments[1],
        )
        assertTrue((ui.transcriptSegments[0] as TranscriptSegmentUi.AnswerBlock).interrupted)
        assertEquals(false, (ui.transcriptSegments[2] as TranscriptSegmentUi.AnswerBlock).interrupted)
    }

    @Test
    fun `answer at end or before thinking or tool calls is not interrupted`() {
        val atEnd =
            assistantMessage(
                state = MessageState.COMPLETE,
                transcript = listOf(MessageTranscriptSegment.AssistantText(ordinal = 0, text = "only")),
            )
        val beforeThinking =
            assistantMessage(
                state = MessageState.COMPLETE,
                transcript =
                    listOf(
                        MessageTranscriptSegment.AssistantText(ordinal = 0, text = "part"),
                        MessageTranscriptSegment.Thinking(
                            ordinal = 1,
                            text = "more",
                            thinkingStartTime = 1L,
                            thinkingEndTime = 2L,
                            thinkingDurationSeconds = 1L,
                        ),
                        MessageTranscriptSegment.UserSteer(ordinal = 2, verbatim = "later steer"),
                    ),
            )
        val beforeToolCalls =
            assistantMessage(
                state = MessageState.COMPLETE,
                transcript =
                    listOf(
                        MessageTranscriptSegment.AssistantText(ordinal = 0, text = "part"),
                        MessageTranscriptSegment.ToolCalls(
                            ordinal = 1,
                            calls =
                                listOf(
                                    ToolCallRecord(
                                        callId = "c1",
                                        toolName = "web_search",
                                        status = ToolCallStatus.COMPLETED,
                                    ),
                                ),
                        ),
                    ),
            )

        assertEquals(false, answerInterrupted(atEnd))
        assertEquals(false, answerInterrupted(beforeThinking))
        assertEquals(false, answerInterrupted(beforeToolCalls))
    }

    @Test
    fun `each steer-closed answer is interrupted in order`() {
        val message =
            assistantMessage(
                state = MessageState.COMPLETE,
                transcript =
                    listOf(
                        MessageTranscriptSegment.AssistantText(ordinal = 0, text = "one"),
                        MessageTranscriptSegment.UserSteer(ordinal = 1, verbatim = "first"),
                        MessageTranscriptSegment.AssistantText(ordinal = 2, text = "two"),
                        MessageTranscriptSegment.UserSteer(ordinal = 3, verbatim = "second"),
                        MessageTranscriptSegment.AssistantText(ordinal = 4, text = "three"),
                    ),
            )

        val ui = mapper.map(message, displayNames)
        val answers = ui.transcriptSegments.filterIsInstance<TranscriptSegmentUi.AnswerBlock>()

        assertEquals(listOf(0, 2, 4), answers.map { it.ordinal })
        assertEquals(listOf(true, true, false), answers.map { it.interrupted })
    }

    @Test
    fun `answer before dropped empty tool wave and steer is interrupted`() {
        val message =
            assistantMessage(
                state = MessageState.COMPLETE,
                transcript =
                    listOf(
                        MessageTranscriptSegment.AssistantText(ordinal = 0, text = "part"),
                        MessageTranscriptSegment.ToolCalls(ordinal = 1, calls = emptyList()),
                        MessageTranscriptSegment.UserSteer(ordinal = 2, verbatim = "use rust instead"),
                    ),
            )

        val ui = mapper.map(message, displayNames)

        assertEquals(2, ui.transcriptSegments.size)
        assertTrue((ui.transcriptSegments[0] as TranscriptSegmentUi.AnswerBlock).interrupted)
    }

    private fun answerInterrupted(message: Message): Boolean =
        mapper
            .map(message, displayNames)
            .transcriptSegments
            .filterIsInstance<TranscriptSegmentUi.AnswerBlock>()
            .single()
            .interrupted

    private fun assistantMessage(
        state: MessageState,
        transcript: List<MessageTranscriptSegment>,
    ): Message =
        Message(
            id = MessageId("assistant"),
            chatId = ChatId("chat"),
            role = Role.ASSISTANT,
            content = Content(text = ""),
            messageState = state,
            transcriptSegments = transcript,
        )
}
