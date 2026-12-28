package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChatMessageProjectionTest {
    private val chatId = ChatId("chat")
    private val assistantMessageId = MessageId("assistant")

    @Test
    fun `projectChatMessages prefers snapshot when db row is partial`() {
        val result =
            projectChatMessages(
                dbMessages =
                    listOf(
                        assistantMessage(
                            content = "partial",
                            state = MessageState.GENERATING,
                        ),
                    ),
                activeSnapshot =
                    snapshot(
                        assistantMessageId = assistantMessageId,
                        content = "streaming answer",
                        state = MessageState.COMPLETE,
                    ),
                activeKey = ActiveChatTurnKey(chatId, assistantMessageId),
            )

        assertEquals(
            "streaming answer",
            result.messages
                .single()
                .content.text,
        )
    }

    @Test
    fun `projectChatMessages merges web search sources from snapshot when Room row is complete but has no sources`() {
        val sources =
            listOf(
                WebSearchSource(
                    messageId = assistantMessageId,
                    title = "ML Ops jobs",
                    url = "https://example.com/jobs",
                    content = "Charleston market overview",
                ),
            )
        val result =
            projectChatMessages(
                dbMessages =
                    listOf(
                        assistantMessage(
                            content = "final answer",
                            state = MessageState.COMPLETE,
                        ),
                    ),
                activeSnapshot =
                    snapshot(
                        assistantMessageId = assistantMessageId,
                        content = "final answer",
                        state = MessageState.COMPLETE,
                        webSearchSources = sources,
                    ),
                activeKey = ActiveChatTurnKey(chatId, assistantMessageId),
            )

        assertEquals(sources, result.messages.single().webSearchSources)
    }

    @Test
    fun `projectChatMessages prefers Room when db row is complete even if snapshot is longer`() {
        val result =
            projectChatMessages(
                dbMessages =
                    listOf(
                        assistantMessage(
                            content = "short",
                            state = MessageState.COMPLETE,
                        ),
                    ),
                activeSnapshot =
                    snapshot(
                        assistantMessageId = assistantMessageId,
                        content = "streaming answer",
                        state = MessageState.COMPLETE,
                    ),
                activeKey = ActiveChatTurnKey(chatId, assistantMessageId),
            )

        assertEquals(
            "short",
            result.messages
                .single()
                .content.text,
        )
    }

    @Test
    // Row 12 (ENC-1194 incident): DB COMPLETE plus a stale THINKING
    // snapshot renders the complete DB row.
    fun `projectChatMessages prefersRoom complete row over stale thinking snapshot`() {
        val result =
            projectChatMessages(
                dbMessages =
                    listOf(
                        assistantMessage(
                            content = "first answer chunk",
                            state = MessageState.COMPLETE,
                        ),
                    ),
                activeSnapshot =
                    snapshot(
                        assistantMessageId = assistantMessageId,
                        content = "first answer chunk",
                        state = MessageState.THINKING,
                    ),
                activeKey = ActiveChatTurnKey(chatId, assistantMessageId),
            )

        val projected = result.messages.single()
        assertEquals("first answer chunk", projected.content.text)
        assertEquals(MessageState.COMPLETE, projected.messageState)
    }

    @Test
    // Row 12/16: DB COMPLETE plus a stale GENERATING snapshot renders
    // complete; the key retires on sight with no acknowledgement.
    fun `projectChatMessages prefersRoom complete row over stale generating snapshot`() {
        val result =
            projectChatMessages(
                dbMessages =
                    listOf(
                        assistantMessage(
                            content = "first answer chunk",
                            state = MessageState.COMPLETE,
                        ),
                    ),
                activeSnapshot =
                    snapshot(
                        assistantMessageId = assistantMessageId,
                        content = "first answer chunk and more",
                        state = MessageState.GENERATING,
                    ),
                activeKey = ActiveChatTurnKey(chatId, assistantMessageId),
            )

        val projected = result.messages.single()
        assertEquals("first answer chunk", projected.content.text)
        assertEquals(MessageState.COMPLETE, projected.messageState)
    }

    // Row 15: a terminal snapshot over a still-PROCESSING row renders
    // complete; once the snapshot retires and the DB row is COMPLETE,
    // the complete row still renders with no indicator resurrection.
    @Test
    fun `projectChatMessages renders terminal snapshot then falls back to complete db row`() {
        val liveResult =
            projectChatMessages(
                dbMessages =
                    listOf(
                        assistantMessage(content = "", state = MessageState.PROCESSING),
                    ),
                activeSnapshot =
                    snapshot(
                        assistantMessageId = assistantMessageId,
                        content = "done",
                        state = MessageState.COMPLETE,
                    ),
                activeKey = ActiveChatTurnKey(chatId, assistantMessageId),
            )
        assertEquals("done", liveResult.messages.single().content.text)
        assertEquals(MessageState.COMPLETE, liveResult.messages.single().messageState)

        val retiredResult =
            projectChatMessages(
                dbMessages =
                    listOf(
                        assistantMessage(content = "done", state = MessageState.COMPLETE),
                    ),
                activeSnapshot = null,
                activeKey = null,
            )
        assertEquals("done", retiredResult.messages.single().content.text)
        assertEquals(MessageState.COMPLETE, retiredResult.messages.single().messageState)
    }

    // Row 15 (ENC-1215): the snapshot retires while the DB row is still
    // PROCESSING (partial persist landed the text but not the terminal
    // state). One projector carries across all three steps, as the live
    // ViewModel holds one: the DB row yields verbatim through the
    // retirement window (PROCESSING, text intact) until the terminal row
    // lands and closes the window at COMPLETE.
    @Test
    fun `projectChatMessages stays continuous when snapshot retires over a still-processing row`() {
        val projector = ChatMessageProjector()

        val liveResult =
            projector.project(
                dbMessages =
                    listOf(
                        assistantMessage(content = "", state = MessageState.PROCESSING),
                    ),
                activeSnapshot =
                    snapshot(
                        assistantMessageId = assistantMessageId,
                        content = "done",
                        state = MessageState.COMPLETE,
                    ),
                activeKey = ActiveChatTurnKey(chatId, assistantMessageId),
            )
        assertEquals("done", liveResult.messages.single().content.text)
        assertEquals(MessageState.COMPLETE, liveResult.messages.single().messageState)

        val retiredResult =
            projector.project(
                dbMessages =
                    listOf(
                        assistantMessage(content = "done", state = MessageState.PROCESSING),
                    ),
                activeSnapshot = null,
                activeKey = null,
            )
        val retiredRow = retiredResult.messages.single()
        assertEquals("done", retiredRow.content.text)
        assertEquals(MessageState.PROCESSING, retiredRow.messageState)

        val settledResult =
            projector.project(
                dbMessages =
                    listOf(
                        assistantMessage(content = "done", state = MessageState.COMPLETE),
                    ),
                activeSnapshot = null,
                activeKey = null,
            )
        assertEquals("done", settledResult.messages.single().content.text)
        assertEquals(MessageState.COMPLETE, settledResult.messages.single().messageState)
    }

    @Test
    fun `projectChatMessages prefers Room when db row matches snapshot content`() {
        val result =
            projectChatMessages(
                dbMessages =
                    listOf(
                        assistantMessage(
                            content = "final answer",
                            state = MessageState.COMPLETE,
                        ),
                    ),
                activeSnapshot =
                    snapshot(
                        assistantMessageId = assistantMessageId,
                        content = "final answer",
                        state = MessageState.COMPLETE,
                    ),
                activeKey = ActiveChatTurnKey(chatId, assistantMessageId),
            )

        assertEquals(
            "final answer",
            result.messages
                .single()
                .content.text,
        )
    }

    @Test
    fun `projectChatMessages prefers Room when db row is longer than snapshot content`() {
        val result =
            projectChatMessages(
                dbMessages =
                    listOf(
                        assistantMessage(
                            content = "final answer with extra room text",
                            state = MessageState.COMPLETE,
                        ),
                    ),
                activeSnapshot =
                    snapshot(
                        assistantMessageId = assistantMessageId,
                        content = "final answer",
                        state = MessageState.COMPLETE,
                    ),
                activeKey = ActiveChatTurnKey(chatId, assistantMessageId),
            )

        assertEquals(
            "final answer with extra room text",
            result.messages
                .single()
                .content.text,
        )
    }

    @Test
    fun `projectChatMessages prefers complete Room content even when snapshot text differs`() {
        val result =
            projectChatMessages(
                dbMessages =
                    listOf(
                        assistantMessage(
                            content = "final answer",
                            state = MessageState.COMPLETE,
                        ),
                    ),
                activeSnapshot =
                    snapshot(
                        assistantMessageId = assistantMessageId,
                        content = "<tool_result>{raw}</tool_result> final answer plus transient trace",
                        state = MessageState.COMPLETE,
                    ),
                activeKey = ActiveChatTurnKey(chatId, assistantMessageId),
            )

        assertEquals(
            "final answer",
            result.messages
                .single()
                .content.text,
        )
    }

    @Test
    fun `projectChatMessages picks per-row winners by db terminality`() {
        val secondMessageId = MessageId("assistant-2")
        val result =
            projectChatMessages(
                dbMessages =
                    listOf(
                        assistantMessage(
                            id = assistantMessageId,
                            content = "first persisted answer",
                            state = MessageState.COMPLETE,
                        ),
                        assistantMessage(
                            id = secondMessageId,
                            content = "second partial",
                            state = MessageState.GENERATING,
                        ),
                    ),
                activeSnapshot =
                    AccumulatedMessages(
                        messages =
                            mapOf(
                                assistantMessageId to
                                    messageSnapshot(
                                        assistantMessageId = assistantMessageId,
                                        content = "first streaming answer",
                                        state = MessageState.COMPLETE,
                                    ),
                                secondMessageId to
                                    messageSnapshot(
                                        assistantMessageId = secondMessageId,
                                        content = "second streaming answer",
                                        state = MessageState.COMPLETE,
                                    ),
                            ),
                    ),
                activeKey = ActiveChatTurnKey(chatId, secondMessageId),
            )

        val projectedById = result.messages.associateBy { it.id }
        assertEquals("first persisted answer", projectedById.getValue(assistantMessageId).content.text)
        assertEquals("second streaming answer", projectedById.getValue(secondMessageId).content.text)
    }

    @Test
    // Row 6: terminal rows render from the DB with no snapshot at all.
    fun `projectChatMessages renders stale previous turn snapshot beside new processing row`() {
        val previousMessageId = MessageId("assistant-prev")
        val newTurnMessageId = MessageId("assistant-new")
        val result =
            projectChatMessages(
                dbMessages =
                    listOf(
                        assistantMessage(
                            id = previousMessageId,
                            content = "previous answer",
                            state = MessageState.COMPLETE,
                        ),
                        assistantMessage(
                            id = newTurnMessageId,
                            content = "",
                            state = MessageState.PROCESSING,
                        ),
                    ),
                activeSnapshot =
                    snapshot(
                        assistantMessageId = previousMessageId,
                        content = "previous answer",
                        state = MessageState.COMPLETE,
                    ),
                activeKey = ActiveChatTurnKey(chatId, newTurnMessageId),
            )

        val projectedById = result.messages.associateBy { it.id }
        assertEquals("previous answer", projectedById.getValue(previousMessageId).content.text)
        assertEquals(MessageState.COMPLETE, projectedById.getValue(previousMessageId).messageState)
        assertEquals(MessageState.PROCESSING, projectedById.getValue(newTurnMessageId).messageState)
    }

    @Test
    fun `projectChatMessages projects Room when snapshot is null`() {
        val result =
            projectChatMessages(
                dbMessages =
                    listOf(
                        assistantMessage(
                            content = "final answer",
                            state = MessageState.COMPLETE,
                        ),
                    ),
                activeSnapshot = null,
                activeKey = null,
            )

        assertEquals(
            "final answer",
            result.messages
                .single()
                .content.text,
        )
    }

    @Test
    fun `complete blank message with only an empty tool calls segment is dropped`() {
        val emptyCalls =
            assistantMessage(content = "", state = MessageState.COMPLETE)
                .copy(
                    transcriptSegments =
                        listOf(MessageTranscriptSegment.ToolCalls(ordinal = 0, calls = emptyList())),
                )
        val withCalls =
            assistantMessage(content = "", state = MessageState.COMPLETE)
                .copy(
                    transcriptSegments =
                        listOf(
                            MessageTranscriptSegment.ToolCalls(
                                ordinal = 0,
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

        val dropped =
            projectChatMessages(dbMessages = listOf(emptyCalls), activeSnapshot = null, activeKey = null)
        val kept =
            projectChatMessages(dbMessages = listOf(withCalls), activeSnapshot = null, activeKey = null)

        assertTrue(dropped.messages.isEmpty(), dropped.messages.toString())
        assertEquals(1, kept.messages.size)
    }

    private fun assistantMessage(
        id: MessageId = assistantMessageId,
        content: String,
        state: MessageState,
    ): Message =
        Message(
            id = id,
            chatId = chatId,
            content = Content(text = content),
            role = Role.ASSISTANT,
            messageState = state,
            createdAt = 1L,
        )

    private fun snapshot(
        assistantMessageId: MessageId,
        content: String,
        state: MessageState,
        webSearchSources: List<WebSearchSource> = emptyList(),
    ): AccumulatedMessages =
        AccumulatedMessages(
            messages =
                mapOf(
                    assistantMessageId to
                        messageSnapshot(
                            assistantMessageId = assistantMessageId,
                            content = content,
                            state = state,
                            webSearchSources = webSearchSources,
                        ),
                ),
        )

    private fun messageSnapshot(
        assistantMessageId: MessageId,
        content: String,
        state: MessageState,
        webSearchSources: List<WebSearchSource> = emptyList(),
    ): MessageSnapshot =
        MessageSnapshot(
            messageId = assistantMessageId,
            modelType = ModelType.DEFAULT,
            content = content,
            thinkingRaw = "",
            messageState = state,
            isComplete = state == MessageState.COMPLETE,
            webSearchSources = webSearchSources,
        )
}
