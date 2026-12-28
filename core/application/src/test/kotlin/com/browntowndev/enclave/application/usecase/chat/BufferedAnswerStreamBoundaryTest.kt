package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * ENC-1239: a short stopped slice enqueues every token on a buffered channel
 * before the collector drains it. The boundary buffered behind those tokens
 * must still split the slice in the accumulator.
 */
class BufferedAnswerStreamBoundaryTest {
    @Test
    fun `boundary buffered behind slice tokens starts a new assistant segment`() =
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
            val channel = Channel<MessageGenerationState>(Channel.BUFFERED)

            // The producer runs to completion before the collector drains.
            channel.send(MessageGenerationState.GeneratingText("partial-", ModelType.FAST))
            channel.send(MessageGenerationState.GeneratingText("slice", ModelType.FAST))
            channel.send(MessageGenerationState.AnswerStreamBoundary(ModelType.FAST))
            channel.send(MessageGenerationState.GeneratingText("resumed", ModelType.FAST))
            channel.close()

            for (state in channel) {
                manager.reduce(state)
            }

            val snapshot = manager.toMessagesState().messages.getValue(MessageId("assistant"))
            val segments = snapshot.transcriptSegments
            assertEquals(2, segments.size)
            assertEquals("partial-slice", (segments[0] as MessageTranscriptSegment.AssistantText).text)
            assertEquals("resumed", (segments[1] as MessageTranscriptSegment.AssistantText).text)
        }
}
