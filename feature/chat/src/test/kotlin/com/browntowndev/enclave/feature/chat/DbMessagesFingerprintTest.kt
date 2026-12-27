package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

class DbMessagesFingerprintTest {
    @Test
    fun `fingerprint ignores content when durable updatedAt is unchanged`() {
        val initial =
            listOf(
                message(
                    id = MessageId("assistant-1"),
                    text = "visible",
                    updatedAt = 100L,
                ),
            )
        val redundant =
            listOf(
                initial.single().copy(content = Content(text = "changed but stale"), updatedAt = 100L),
            )

        assertEquals(initial.dbMessagesFingerprintForTesting(), redundant.dbMessagesFingerprintForTesting())
    }

    @Test
    fun `fingerprint changes when any message updatedAt changes`() {
        val initial =
            listOf(
                message(id = MessageId("user-1"), text = "prompt", updatedAt = 100L),
                message(id = MessageId("assistant-1"), text = "answer", updatedAt = 200L),
            )
        val editedEarlierMessage =
            listOf(
                initial.first().copy(content = Content(text = "edited prompt"), updatedAt = 300L),
                initial.last(),
            )

        assertNotEquals(
            initial.dbMessagesFingerprintForTesting(),
            editedEarlierMessage.dbMessagesFingerprintForTesting(),
        )
    }

    @Test
    fun `fingerprint changes when messageState changes but updatedAt is unchanged`() {
        val initial =
            listOf(
                message(
                    id = MessageId("assistant-1"),
                    text = "thinking",
                    updatedAt = 100L,
                    messageState = MessageState.THINKING,
                ),
            )
        val cancelled =
            listOf(
                initial.single().copy(messageState = MessageState.COMPLETE),
            )

        assertNotEquals(
            initial.dbMessagesFingerprintForTesting(),
            cancelled.dbMessagesFingerprintForTesting(),
        )
    }

    @Test
    fun `fingerprint falls back to structural message equality when updatedAt is absent`() {
        val initial =
            listOf(
                message(
                    id = MessageId("assistant-1"),
                    text = "visible",
                    updatedAt = null,
                ),
            )
        val advancedText =
            listOf(
                initial.single().copy(content = Content(text = "visible answer")),
            )

        assertNotEquals(initial.dbMessagesFingerprintForTesting(), advancedText.dbMessagesFingerprintForTesting())
    }

    @Test
    fun `fingerprint changes when a tool call status changes but updatedAt is unchanged`() {
        val running =
            message(id = MessageId("assistant-1"), text = "answer", updatedAt = 100L).copy(
                transcriptSegments =
                    listOf(
                        MessageTranscriptSegment.ToolCalls(
                            ordinal = 0,
                            calls =
                                listOf(
                                    ToolCallRecord(
                                        callId = "c-1",
                                        toolName = "web_search",
                                        status = ToolCallStatus.RUNNING,
                                    ),
                                ),
                        ),
                    ),
            )
        val interruptedCall =
            ToolCallRecord(callId = "c-1", toolName = "web_search", status = ToolCallStatus.INTERRUPTED)
        val interrupted =
            running.copy(
                transcriptSegments =
                    listOf(
                        MessageTranscriptSegment.ToolCalls(ordinal = 0, calls = listOf(interruptedCall)),
                    ),
            )

        assertNotEquals(
            listOf(running).dbMessagesFingerprintForTesting(),
            listOf(interrupted).dbMessagesFingerprintForTesting(),
        )
    }

    private fun message(
        id: MessageId,
        text: String,
        updatedAt: Long?,
        messageState: MessageState = MessageState.PROCESSING,
    ): Message =
        Message(
            id = id,
            chatId = ChatId("chat-1"),
            content = Content(text = text),
            role = Role.ASSISTANT,
            messageState = messageState,
            createdAt = 1L,
            updatedAt = updatedAt,
        )
}
