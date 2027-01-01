package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * TDD tests for [ChatMessageProjector].
 *
 * RED before Phase 2 (class doesn't exist / no caching).
 * GREEN after converting projectChatMessages to a stateful projector with per-message cache.
 */
class ChatMessageProjectorTest {
    private val chatId = ChatId("chat")
    private val projector = ChatMessageProjector()

    // ---------------------------------------------------------------------------
    // Memo test — identical inputs → same result list reference
    // ---------------------------------------------------------------------------

    /**
     * Without caching: each call to projectChatMessages() returns a new List via sortedBy().
     * With ChatMessageProjector: identical inputs return the cached result reference.
     *
     * RED: assertSame fails because projectChatMessages returns a new list each time.
     * GREEN: projector returns the cached result when all inputs are equal.
     */
    @Test
    fun `project returns referentially equal result when called twice with identical inputs`() {
        val dbMessages = (1..5).map { i -> dbMessage(MessageId("msg-$i"), createdAt = i.toLong()) }

        val first = projector.project(dbMessages, null, null)
        val second = projector.project(dbMessages, null, null)

        assertSame(
            first.messages,
            second.messages,
            "Same inputs must return the same list reference — not a freshly allocated sortedBy() copy",
        )
    }

    /**
     * Changing a snapshot triggers a new result (cache miss at list level), but
     * same-inputs between two consecutive calls with the SAME snapshot also memoises.
     */
    @Test
    fun `project returns referentially equal result when snapshot is the same reference`() {
        val msgId = MessageId("msg-1")
        val dbMessages = listOf(dbMessage(msgId, state = MessageState.PROCESSING))
        val snapshot = makeSnapshot(msgId, "partial")
        val key = ActiveChatTurnKey(chatId, msgId)

        val first = projector.project(dbMessages, snapshot, key)
        val second = projector.project(dbMessages, snapshot, key)

        assertSame(first.messages, second.messages)
    }

    // ---------------------------------------------------------------------------
    // Incremental test — only changed messages are reallocated
    // ---------------------------------------------------------------------------

    /**
     * 50 messages all have an active generating snapshot (so every projected Message
     * comes from MessageSnapshot.toMessage(), not the DB reference directly).
     *
     * On the second projection only the last snapshot changes.
     *
     * Without per-message cache: ALL 50 Messages are newly allocated on each call.
     * With cache: first 49 keep the same Message reference; only index 49 is new.
     *
     * RED: assertSame on index 0–48 fails because toMessage() always allocates a new object.
     * GREEN: projector reuses the prior Message for unchanged (dbMessage, snapshot) pairs.
     */
    @Test
    fun `project reuses Message instances for unchanged db-message plus snapshot pairs`() {
        val msgIds = (1..50).map { i -> MessageId("msg-$i") }
        val dbMessages =
            msgIds.mapIndexed { i, id ->
                dbMessage(id, createdAt = i.toLong(), state = MessageState.PROCESSING)
            }
        val lastId = msgIds.last()
        val key = ActiveChatTurnKey(chatId, lastId)

        // All 50 messages have a GENERATING snapshot so toMessage() is called for each.
        val snapshot1 =
            AccumulatedMessages(
                messages =
                    msgIds.associateWith { id ->
                        generatingSnapshot(id, content = "initial")
                    },
            )
        val first = projector.project(dbMessages, snapshot1, key)

        // Only change the last snapshot's content.
        val snapshot2 =
            AccumulatedMessages(
                messages =
                    msgIds.associateWith { id ->
                        generatingSnapshot(id, content = if (id == lastId) "new token" else "initial")
                    },
            )
        val second = projector.project(dbMessages, snapshot2, key)

        for (i in 0 until 49) {
            assertSame(
                first.messages[i],
                second.messages[i],
                "Message at index $i should be the same reference (snapshot unchanged)",
            )
        }
        assertNotSame(
            first.messages[49],
            second.messages[49],
            "Last message must be a new instance (snapshot changed)",
        )
    }

    // ---------------------------------------------------------------------------
    // Ordering invariant — sort is preserved regardless of cache state
    // ---------------------------------------------------------------------------

    /**
     * Out-of-order createdAt values must still produce a chronologically sorted list.
     * Tests that the cache never returns results in insertion order when createdAt differs.
     */
    @Test
    fun `project produces chronologically sorted output for out-of-order db messages`() {
        val messages =
            listOf(
                dbMessage(MessageId("msg-c"), createdAt = 300L),
                dbMessage(MessageId("msg-a"), createdAt = 100L),
                dbMessage(MessageId("msg-b"), createdAt = 200L),
            )

        val result = projector.project(messages, null, null)

        assertEquals(
            listOf(MessageId("msg-a"), MessageId("msg-b"), MessageId("msg-c")),
            result.messages.map { it.id },
        )
    }

    /**
     * Sort order is still correct after a cache hit (memo path must not skip sorting).
     */
    @Test
    fun `project preserves sort order on cache-hit result`() {
        val messages =
            listOf(
                dbMessage(MessageId("msg-c"), createdAt = 300L),
                dbMessage(MessageId("msg-a"), createdAt = 100L),
                dbMessage(MessageId("msg-b"), createdAt = 200L),
            )
        projector.project(messages, null, null) // warm cache
        val result = projector.project(messages, null, null) // cache hit

        assertEquals(
            listOf(MessageId("msg-a"), MessageId("msg-b"), MessageId("msg-c")),
            result.messages.map { it.id },
        )
    }

    // Row 16 (ENC-1194 slice D): the terminal DB row wins with no
    // acknowledgement; a memo hit after the key moves on still renders it.
    @Test
    fun `project renders terminal db row after active key moves to a new turn`() {
        val previousAssistantId = MessageId("assistant-prev")
        val newAssistantId = MessageId("assistant-new")
        val previousKey = ActiveChatTurnKey(chatId, previousAssistantId)
        val newKey = ActiveChatTurnKey(chatId, newAssistantId)
        val dbMessages =
            listOf(
                dbMessage(previousAssistantId, state = MessageState.COMPLETE),
                dbMessage(newAssistantId, state = MessageState.PROCESSING),
            )
        val staleSnapshot =
            makeSnapshot(
                id = previousAssistantId,
                content = "previous answer",
            ).let { snapshot ->
                AccumulatedMessages(
                    messages =
                        mapOf(
                            previousAssistantId to
                                snapshot.messages.getValue(previousAssistantId).copy(
                                    messageState = MessageState.GENERATING,
                                ),
                        ),
                )
            }

        val first = projector.project(dbMessages, staleSnapshot, previousKey)
        val second = projector.project(dbMessages, staleSnapshot, newKey)

        val projectedById = second.messages.associateBy { it.id }
        assertEquals(MessageState.COMPLETE, projectedById.getValue(previousAssistantId).messageState)
        assertEquals(MessageState.PROCESSING, projectedById.getValue(newAssistantId).messageState)
        assertEquals(first.messages, second.messages)
    }

    @Test
    fun `orphan thinking snapshot shows Processing until durable db row exists`() {
        val newAssistantId = MessageId("assistant-new")
        val newKey = ActiveChatTurnKey(chatId, newAssistantId)
        val thinkingSnapshot =
            AccumulatedMessages(
                messages =
                    mapOf(
                        newAssistantId to
                            MessageSnapshot(
                                messageId = newAssistantId,
                                modelType = ModelType.DEFAULT,
                                content = "",
                                thinkingRaw = "planning",
                                messageState = MessageState.THINKING,
                            ),
                    ),
            )

        val orphanOnly = projector.project(emptyList(), thinkingSnapshot, newKey)
        assertEquals(MessageState.PROCESSING, orphanOnly.messages.single().messageState)
        assertTrue(
            orphanOnly.messages
                .single()
                .transcriptSegments
                .isEmpty(),
        )

        val withDbRow =
            projector.project(
                listOf(dbMessage(newAssistantId, state = MessageState.PROCESSING)),
                thinkingSnapshot,
                newKey,
            )
        assertEquals(MessageState.THINKING, withDbRow.messages.single().messageState)
    }

    // ---------------------------------------------------------------------------

    @Test
    fun `FAILED db row plus stale generating snapshot renders failed terminal never generating`() {
        val localProjector = ChatMessageProjector()
        val assistantId = MessageId("assistant")
        val failedRow =
            dbMessage(assistantId, state = MessageState.FAILED)
                .copy(content = Content("partial answer"), failureKind = "BUSY")
        val staleSnapshot = makeSnapshot(assistantId, "stale live text")

        val result = localProjector.project(listOf(failedRow), staleSnapshot, ActiveChatTurnKey(chatId, assistantId))

        val projected = result.messages.single()
        assertEquals(MessageState.FAILED, projected.messageState)
        assertEquals("BUSY", projected.failureKind)
        assertEquals("partial answer", projected.content.text)
        assertEquals(
            com.browntowndev.enclave.domain.model.chat.TurnPhase.Terminal(
                com.browntowndev.enclave.domain.model.chat.TurnOutcome.Failed(
                    com.browntowndev.enclave.domain.model.chat.TurnFailureKind.Classified(
                        ChatInferenceFailureKind.BUSY,
                    ),
                ),
            ),
            com.browntowndev.enclave.domain.model.chat.resolvedTurnPhase(
                null,
                projected.messageState,
                projected.failureKind,
            ),
        )
    }

    @Test
    fun `CANCELLED db row wins over stale snapshot and keeps its state`() {
        val localProjector = ChatMessageProjector()
        val assistantId = MessageId("assistant")
        val cancelledRow =
            dbMessage(assistantId, state = MessageState.CANCELLED).copy(content = Content("kept text"))
        val staleSnapshot = makeSnapshot(assistantId, "stale live text")

        val result =
            localProjector.project(listOf(cancelledRow), staleSnapshot, ActiveChatTurnKey(chatId, assistantId))

        val projected = result.messages.single()
        assertEquals(MessageState.CANCELLED, projected.messageState)
        assertEquals("kept text", projected.content.text)
    }

    private fun dbMessage(
        id: MessageId,
        createdAt: Long = 1L,
        state: MessageState = MessageState.COMPLETE,
    ) = Message(
        id = id,
        chatId = chatId,
        content = Content("content for ${id.value}"),
        role = Role.ASSISTANT,
        messageState = state,
        createdAt = createdAt,
    )

    private fun userMessage(
        id: MessageId,
        text: String,
        createdAt: Long,
    ) = Message(
        id = id,
        chatId = chatId,
        role = Role.USER,
        content = Content(text),
        messageState = MessageState.COMPLETE,
        createdAt = createdAt,
    )

    private fun deadMessage(
        id: MessageId,
        createdAt: Long,
        content: String,
        kind: ChatInferenceFailureKind?,
    ) = dbMessage(id, createdAt = createdAt, state = MessageState.FAILED)
        .copy(content = Content(content), failureKind = kind?.name)

    private fun durableRowPair(content: String): List<Message> =
        listOf(
            userMessage(MessageId("user-1"), "Write my essay", 1L),
            deadMessage(MessageId("dead-assistant"), 2L, content, ChatInferenceFailureKind.INTERRUPTED),
        )

    private fun makeSnapshot(
        id: MessageId,
        content: String,
    ): AccumulatedMessages = AccumulatedMessages(messages = mapOf(id to generatingSnapshot(id, content)))

    private fun generatingSnapshot(
        id: MessageId,
        content: String,
    ): MessageSnapshot =
        MessageSnapshot(
            messageId = id,
            modelType = ModelType.MAIN,
            content = content,
            thinkingRaw = "",
            isComplete = false,
        )

    @Test
    fun `project invalidates cached message when db content changes without snapshot`() {
        val msgId = MessageId("msg-1")
        val initialDb = dbMessage(msgId, state = MessageState.GENERATING).copy(content = Content("visible"))
        val updatedDb = initialDb.copy(content = Content("visible answer"))

        val first = projector.project(listOf(initialDb), null, null)
        val second = projector.project(listOf(updatedDb), null, null)

        assertNotSame(first.messages.single(), second.messages.single())
        assertEquals(
            "visible answer",
            second.messages
                .single()
                .content.text,
        )
    }

    // ---------------------------------------------------------------------------
    // Failed turns raise snackbar notices; the transcript keeps partial text only (ENC-1073, supersedes ENC-275 copy rendering)
    // ---------------------------------------------------------------------------

    private fun failedSnapshot(
        id: MessageId,
        content: String,
        kind: ChatInferenceFailureKind,
        correlationId: String? = null,
    ): AccumulatedMessages =
        AccumulatedMessages(
            messages =
                mapOf(
                    id to
                        MessageSnapshot(
                            messageId = id,
                            modelType = ModelType.DEFAULT,
                            content = content,
                            thinkingRaw = "",
                            messageState = MessageState.FAILED,
                            failureKindCode = kind.name,
                            failureErrorCategory =
                                ChatInferenceErrorCategory.TRANSPORT_FAILURE,
                            failureKind = kind,
                            failureCorrelationId = correlationId,
                        ),
                ),
        )

    @Test
    fun `failed live snapshot keeps partial text only and drains one inline partial notice`() {
        val localProjector = ChatMessageProjector()
        val assistantId = MessageId("assistant")
        val key = ActiveChatTurnKey(chatId, assistantId)
        val snapshot =
            failedSnapshot(
                assistantId,
                content = "partial answer",
                kind = ChatInferenceFailureKind.TRANSPORT_FAILURE,
            )
        val dbMessages =
            listOf(dbMessage(assistantId, state = MessageState.GENERATING).copy(content = Content("partial answer")))

        val result = localProjector.project(dbMessages, snapshot, key)

        assertEquals("partial answer", result.messages.single().content.text)
        val notice = localProjector.drainNotices().single()
        assertEquals(null, notice.action)
        assertEquals("The response didn't finish", notice.title)
        assertEquals(assistantId.value, notice.targetMessageId)
        assertTrue(notice.isPartialStream)
        assertTrue(localProjector.drainNotices().isEmpty())
    }

    @Test
    fun `blank failed snapshot adds no assistant message and binds error to user message`() {
        val localProjector = ChatMessageProjector()
        val userId = MessageId("user-1")
        val assistantId = MessageId("assistant")
        val key = ActiveChatTurnKey(chatId, assistantId)
        val userRow =
            Message(
                id = userId,
                chatId = chatId,
                role = Role.USER,
                content = Content("hello"),
                messageState = MessageState.COMPLETE,
                createdAt = 1L,
            )
        val snapshot =
            failedSnapshot(
                assistantId,
                content = "",
                kind = ChatInferenceFailureKind.UNKNOWN,
                correlationId = "A7F3-92C1",
            )

        val result = localProjector.project(listOf(userRow), snapshot, key)

        assertEquals(listOf(userId), result.messages.map { it.id })
        val notice = localProjector.drainNotices().single()
        assertEquals(userId.value, notice.targetMessageId)
        assertEquals("A7F3-92C1", notice.correlationId)
        assertFalse(notice.isPartialStream)
    }

    @Test
    fun `failure notice fires once and partial text survives hand-off`() {
        val localProjector = ChatMessageProjector()
        val assistantId = MessageId("assistant")
        val key = ActiveChatTurnKey(chatId, assistantId)
        val snapshot =
            failedSnapshot(
                assistantId,
                content = "partial answer",
                kind = ChatInferenceFailureKind.TRANSPORT_FAILURE,
            )
        val persisted =
            dbMessage(assistantId, state = MessageState.COMPLETE).copy(content = Content("partial answer"))

        val handedOff = localProjector.project(listOf(persisted), snapshot, key)
        assertEquals("partial answer", handedOff.messages.single().content.text)
        assertEquals(1, localProjector.drainNotices().size)

        // After acknowledgement the snapshot is dropped; no second notice and
        // still no error text on the persisted row.
        val afterAck = localProjector.project(listOf(persisted), null, null)
        assertEquals("partial answer", afterAck.messages.single().content.text)
        assertTrue(localProjector.drainNotices().isEmpty())
    }

    @Test
    fun `legacy persisted row already carrying baked copy is not doubled`() {
        val localProjector = ChatMessageProjector()
        val assistantId = MessageId("assistant")
        val key = ActiveChatTurnKey(chatId, assistantId)
        val snapshot =
            failedSnapshot(
                assistantId,
                content = "partial answer",
                kind = ChatInferenceFailureKind.TRANSPORT_FAILURE,
            )
        val generating =
            dbMessage(assistantId, state = MessageState.GENERATING).copy(content = Content("partial answer"))
        localProjector.project(listOf(generating), snapshot, key)

        val legacyText =
            "partial answer\n\nYour model provider is temporarily unavailable.\n\nTry again in a few moments."
        val legacyRow =
            dbMessage(assistantId, state = MessageState.COMPLETE).copy(content = Content(legacyText))
        val result = localProjector.project(listOf(legacyRow), null, null)

        assertEquals(legacyText, result.messages.single().content.text)
    }

    @Test
    fun `durable blank failed interrupted row is kept and binds its notice to the user message`() {
        val localProjector = ChatMessageProjector()
        val userId = MessageId("user-1")
        val assistantId = MessageId("dead-assistant")
        val result = localProjector.project(durableRowPair(""), null, null)

        assertEquals(listOf(userId, assistantId), result.messages.map { it.id })
        val notice = localProjector.drainNotices().single()
        assertEquals(userId.value, notice.targetMessageId)
        assertFalse(notice.isPartialStream)
        assertEquals("The response didn't finish", notice.title)
    }

    @Test
    fun `durable partial failed interrupted row binds its notice to the assistant row`() {
        val localProjector = ChatMessageProjector()
        val userId = MessageId("user-1")
        val assistantId = MessageId("dead-assistant")
        val result = localProjector.project(durableRowPair("Halfway there"), null, null)

        assertEquals(listOf(userId, assistantId), result.messages.map { it.id })
        val notice = localProjector.drainNotices().single()
        assertEquals(assistantId.value, notice.targetMessageId)
        assertTrue(notice.isPartialStream)
        assertEquals("The response didn't finish", notice.title)
    }

    @Test
    fun `durable failed notice fires once across projections`() {
        val localProjector = ChatMessageProjector()
        val rows = durableRowPair("")

        localProjector.project(rows, null, null)
        assertEquals(1, localProjector.drainNotices().size)

        localProjector.project(rows.map { it.copy() }, null, null)
        assertTrue(localProjector.drainNotices().isEmpty())
    }

    @Test
    fun `durable failed row without a failure kind is still dropped without a notice`() {
        val localProjector = ChatMessageProjector()
        val assistantId = MessageId("dead-assistant")
        val deadRow =
            deadMessage(assistantId, 1L, "", null)

        val result = localProjector.project(listOf(deadRow), null, null)

        assertTrue(result.messages.isEmpty())
        assertTrue(localProjector.drainNotices().isEmpty())
    }

    @Test
    fun `superseded historical interrupted row is dropped again without a notice`() {
        val localProjector = ChatMessageProjector()
        val rows =
            listOf(
                userMessage(MessageId("user-1"), "first", 1L),
                deadMessage(MessageId("dead"), 2L, "", ChatInferenceFailureKind.INTERRUPTED),
                userMessage(MessageId("user-2"), "retry", 3L),
                dbMessage(MessageId("later"), createdAt = 4L, state = MessageState.COMPLETE),
            )

        val result = localProjector.project(rows, null, null)

        assertFalse(result.messages.any { it.id.value == "dead" })
        assertTrue(localProjector.drainNotices().isEmpty())
    }

    @Test
    fun `latest failed row with a non-interrupted kind gets no durable notice`() {
        val localProjector = ChatMessageProjector()
        val rows =
            listOf(
                userMessage(MessageId("user-1"), "first", 1L),
                deadMessage(MessageId("dead"), 2L, "", ChatInferenceFailureKind.NETWORK_OFFLINE),
            )

        val result = localProjector.project(rows, null, null)

        assertEquals(listOf(MessageId("user-1")), result.messages.map { it.id })
        assertTrue(localProjector.drainNotices().isEmpty())
    }

    @Test
    fun `live blank failure hand-off keeps the persisted row without a second notice`() {
        val localProjector = ChatMessageProjector()
        val userId = MessageId("user-1")
        val assistantId = MessageId("dead-assistant")
        val userRow = userMessage(userId, "Write my essay", 1L)
        val snapshot = failedSnapshot(assistantId, "", ChatInferenceFailureKind.INTERRUPTED)
        val key = ActiveChatTurnKey(chatId, assistantId)

        val live = localProjector.project(listOf(userRow), snapshot, key)
        assertEquals(listOf(userId), live.messages.map { it.id })
        assertEquals(1, localProjector.drainNotices().size)

        val deadRow =
            deadMessage(assistantId, 2L, "", ChatInferenceFailureKind.INTERRUPTED)
        val handedOff = localProjector.project(listOf(userRow, deadRow), null, null)

        assertEquals(listOf(userId, assistantId), handedOff.messages.map { it.id })
        assertTrue(localProjector.drainNotices().isEmpty())
    }

    @Test
    fun `durable notice fires when the live snapshot is stale over the failed row`() {
        val localProjector = ChatMessageProjector()
        val userId = MessageId("user-1")
        val assistantId = MessageId("dead-assistant")
        val rows = durableRowPair("")
        val stale =
            AccumulatedMessages(
                messages = mapOf(assistantId to generatingSnapshot(assistantId, "")),
            )

        val result = localProjector.project(rows, stale, ActiveChatTurnKey(chatId, assistantId))

        assertEquals(listOf(userId, assistantId), result.messages.map { it.id })
        val notice = localProjector.drainNotices().single()
        assertEquals(userId.value, notice.targetMessageId)
    }

    @Test
    fun `stateless blank persisted assistant row is excluded without a snapshot`() {
        val localProjector = ChatMessageProjector()
        val blankId = MessageId("blank-assistant")
        val keptId = MessageId("kept-assistant")
        val blankRow =
            dbMessage(blankId, state = MessageState.COMPLETE).copy(content = Content(""))
        val keptRow = dbMessage(keptId, createdAt = 2L, state = MessageState.COMPLETE)

        val result = localProjector.project(listOf(blankRow, keptRow), null, null)

        assertEquals(listOf(keptId), result.messages.map { it.id })
    }

    @Test
    fun `two failed snapshots for one user message drain exactly one notice`() {
        val localProjector = ChatMessageProjector()
        val userId = MessageId("user")
        val firstAssistantId = MessageId("assistant-1")
        val secondAssistantId = MessageId("assistant-2")
        val userRow =
            Message(
                id = userId,
                chatId = chatId,
                role = Role.USER,
                content = Content("please help"),
                messageState = MessageState.COMPLETE,
                createdAt = 1L,
            )
        val snapshot =
            AccumulatedMessages(
                messages =
                    mapOf(
                        firstAssistantId to
                            failedSnapshot(firstAssistantId, "", ChatInferenceFailureKind.TRANSPORT_FAILURE)
                                .messages.getValue(firstAssistantId),
                        secondAssistantId to
                            failedSnapshot(secondAssistantId, "", ChatInferenceFailureKind.RATE_LIMITED)
                                .messages.getValue(secondAssistantId),
                    ),
            )

        localProjector.project(listOf(userRow), snapshot, ActiveChatTurnKey(chatId, firstAssistantId))

        assertEquals(1, localProjector.drainNotices().size)
    }

    @Test
    fun `typed TOOL_BLOCKED snapshot drains one inline notice and renders no assistant message`() {
        val localProjector = ChatMessageProjector()
        val userId = MessageId("user")
        val assistantId = MessageId("assistant-blocked")
        val userRow =
            Message(
                id = userId,
                chatId = chatId,
                role = Role.USER,
                content = Content("please help"),
                messageState = MessageState.COMPLETE,
                createdAt = 1L,
            )
        val snapshot =
            AccumulatedMessages(
                messages =
                    mapOf(
                        assistantId to
                            MessageSnapshot(
                                messageId = assistantId,
                                modelType = ModelType.DEFAULT,
                                content = "",
                                thinkingRaw = "",
                                messageState = MessageState.COMPLETE,
                                failureErrorCategory = ChatInferenceErrorCategory.GENERIC,
                                failureKind = ChatInferenceFailureKind.TOOL_BLOCKED,
                            ),
                    ),
            )

        val result =
            localProjector.project(listOf(userRow), snapshot, ActiveChatTurnKey(chatId, assistantId))

        assertEquals(listOf(userId), result.messages.map { it.id })
        val notice = localProjector.drainNotices().single()
        assertEquals("That action was blocked", notice.title)
        assertEquals(com.browntowndev.enclave.feature.chat.mapping.ChatTurnErrorAction.RETRY, notice.action)
        assertEquals(userId.value, notice.targetMessageId)
    }

    @Test
    fun `blank failure with no user row defers notice until user row arrives`() {
        val localProjector = ChatMessageProjector()
        val chatId = ChatId("chat-defer")
        val userId = MessageId("user-defer")
        val assistantId = MessageId("assistant-defer")
        val snapshot =
            AccumulatedMessages(
                messages =
                    mapOf(
                        assistantId to
                            MessageSnapshot(
                                messageId = assistantId,
                                modelType = ModelType.DEFAULT,
                                content = "",
                                thinkingRaw = "",
                                messageState = MessageState.COMPLETE,
                                failureErrorCategory = ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE,
                                failureKind = ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
                            ),
                    ),
            )

        localProjector.project(emptyList(), snapshot, ActiveChatTurnKey(chatId, assistantId))
        assertTrue(localProjector.drainNotices().isEmpty())

        val userRow =
            Message(
                id = userId,
                chatId = chatId,
                role = Role.USER,
                content = Content("Hello"),
                messageState = MessageState.COMPLETE,
                createdAt = 1L,
            )
        localProjector.project(listOf(userRow), snapshot, ActiveChatTurnKey(chatId, assistantId))
        val notice = localProjector.drainNotices().single()
        assertEquals(userId.value, notice.targetMessageId)
    }

    @Test
    fun `db FAILED row settling after priming drains one notice without a snapshot (ENC-1474)`() {
        val localProjector = ChatMessageProjector()
        val userId = MessageId("user-1474")
        val assistantId = MessageId("assistant-1474")
        val userRow =
            Message(
                id = userId,
                chatId = chatId,
                role = Role.USER,
                content = Content("hello"),
                messageState = MessageState.COMPLETE,
                createdAt = 1L,
            )

        // First projection primes against history: the pre-existing FAILED
        // row stays silent.
        val historicalRow =
            dbMessage(MessageId("assistant-old"), createdAt = 2L, state = MessageState.FAILED)
                .copy(failureKind = ChatInferenceFailureKind.UNKNOWN.name)
        localProjector.project(listOf(userRow, historicalRow), null, null)
        assertTrue(localProjector.drainNotices().isEmpty())

        // The live turn settles FAILED in the DB before any terminal snapshot
        // is consumed (observe key retired to null): the notice still fires,
        // carrying the persisted correlation reference (ENC-1474).
        val failedRow =
            dbMessage(assistantId, createdAt = 3L, state = MessageState.FAILED)
                .copy(
                    content = Content(""),
                    failureKind = ChatInferenceFailureKind.UNKNOWN.name,
                    failureCorrelationId = "A7F3-92C1",
                )
        val result = localProjector.project(listOf(userRow, failedRow), null, null)

        assertEquals(listOf(userId), result.messages.map { it.id })
        val notice = localProjector.drainNotices().single()
        assertEquals(userId.value, notice.targetMessageId)
        assertEquals("A7F3-92C1", notice.correlationId)
        assertFalse(notice.isPartialStream)

        // Re-projection does not re-notify.
        localProjector.project(listOf(userRow, failedRow), null, null)
        assertTrue(localProjector.drainNotices().isEmpty())
    }

    @Test
    fun `empty first projection after switch does not prime against later history (ENC-1474)`() {
        val localProjector = ChatMessageProjector()
        val switchedChatId = ChatId("chat-switched-1474")
        localProjector.onActiveChatChanged(switchedChatId)

        // The pre-navigation merged list is empty; priming on it would let
        // the next history list raise a spurious notice for an old failure.
        localProjector.project(emptyList(), null, null)

        val userRow =
            Message(
                id = MessageId("user-switch-1474"),
                chatId = switchedChatId,
                role = Role.USER,
                content = Content("hello"),
                messageState = MessageState.COMPLETE,
                createdAt = 1L,
            )
        val historicalRow =
            dbMessage(MessageId("assistant-switch-old"), createdAt = 2L, state = MessageState.FAILED)
                .copy(
                    chatId = switchedChatId,
                    content = Content(""),
                    failureKind = ChatInferenceFailureKind.UNKNOWN.name,
                )
        localProjector.project(listOf(userRow, historicalRow), null, null)
        assertTrue(localProjector.drainNotices().isEmpty())
    }

    @Test
    fun `stale previous-chat list after switch does not prime (ENC-1474)`() {
        val localProjector = ChatMessageProjector()
        val switchedChatId = ChatId("chat-stale-1474")
        localProjector.onActiveChatChanged(switchedChatId)

        // The replayed merged list still carries the previous chat's rows.
        val staleUser =
            Message(
                id = MessageId("user-stale-1474"),
                chatId = ChatId("chat-previous-1474"),
                role = Role.USER,
                content = Content("old"),
                messageState = MessageState.COMPLETE,
                createdAt = 1L,
            )
        val staleFailed =
            dbMessage(MessageId("assistant-stale-1474"), createdAt = 2L, state = MessageState.FAILED)
                .copy(
                    chatId = ChatId("chat-previous-1474"),
                    content = Content(""),
                    failureKind = ChatInferenceFailureKind.UNKNOWN.name,
                )
        localProjector.project(listOf(staleUser, staleFailed), null, null)
        assertTrue(localProjector.drainNotices().isEmpty())

        // The new chat's own history primes silently once it arrives.
        val userRow =
            Message(
                id = MessageId("user-stale-new-1474"),
                chatId = switchedChatId,
                role = Role.USER,
                content = Content("hello"),
                messageState = MessageState.COMPLETE,
                createdAt = 1L,
            )
        val historicalRow =
            dbMessage(MessageId("assistant-stale-new"), createdAt = 2L, state = MessageState.FAILED)
                .copy(
                    chatId = switchedChatId,
                    content = Content(""),
                    failureKind = ChatInferenceFailureKind.UNKNOWN.name,
                )
        localProjector.project(listOf(userRow, historicalRow), null, null)
        assertTrue(localProjector.drainNotices().isEmpty())
    }
}
