package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.repository.SteerHandoffPort
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeTurnSteerPort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.model.chat.SteerRowText
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// ENC-1265: reconcile hands deliverable handoffs to the registry stash so
// the chat-open reader can auto-start the degraded follow-up turn through
// the same freshness-checked preparation as a live settle.
class ReconcileDeadTurnsAutostartTest {
    private val chatId = ChatId("chat")
    private val assistantMessageId = MessageId("assistant")

    @Test
    fun `invoke degrades an orphan and stashes its handoff for the chat-open reader`() =
        runTest {
            val steerId = SteerId("steer-1")
            val port = FakeTurnSteerPort()
            assertTrue(port.insertPending(pendingRow(steerId, "still here")))
            val messages = FakeMessagePort()
            val registry = TurnSessionRegistry()
            val useCase = useCase(port, messages, registry)

            val result = useCase(chatId)

            assertEquals(1, result.degradedSteerCount)
            val stashed = registry.pendingDegradedHandoffs(chatId)
            assertEquals(listOf(steerId), stashed.map { it.id })
            assertEquals("still here", stashed.single().plainUserText)
            assertEquals(MessageId(steerId.value), stashed.single().userMessageId)
            assertTrue(stashed.single().sendImmediately)
        }

    @Test
    fun `second invoke counts no fresh degrade and keeps exactly one stashed handoff`() =
        runTest {
            val steerId = SteerId("steer-1")
            val port = FakeTurnSteerPort()
            assertTrue(port.insertPending(pendingRow(steerId, "still here")))
            val messages = FakeMessagePort()
            val registry = TurnSessionRegistry()
            val useCase = useCase(port, messages, registry)

            useCase(chatId)
            val second = useCase(chatId)

            assertEquals(0, second.degradedSteerCount)
            assertTrue(second.degradedHandoffs.isEmpty())
            assertEquals(listOf(steerId), registry.pendingDegradedHandoffs(chatId).map { it.id })
            assertEquals(1, messages.messages().size)
        }

    @Test
    fun `invoke recovers an already-saved degraded row without counting a fresh degrade`() =
        runTest {
            val steerId = SteerId("steer-1")
            val port = FakeTurnSteerPort()
            val row = pendingRow(steerId, "saved before the crash")
            assertTrue(port.insertPending(row))
            assertTrue(port.transition(row.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN), SteerPhase.PENDING))
            val messages = FakeMessagePort()
            val writer = MessagePortSteerHandoffWriter(messages, TestClock())
            writer.savePlainUserMessage(chatId, steerId, row.verbatim)
            // Fresh registry: the previous process and its stash are gone.
            val registry = TurnSessionRegistry()
            val useCase = useCase(port, messages, registry)

            val result = useCase(chatId)

            assertEquals(0, result.degradedSteerCount)
            assertTrue(result.degradedHandoffs.isEmpty())
            val stashed = registry.pendingDegradedHandoffs(chatId)
            assertEquals(listOf(steerId), stashed.map { it.id })
            assertEquals("saved before the crash", stashed.single().plainUserText)
            assertTrue(stashed.single().sendImmediately)
            assertEquals(1, messages.messages().size)
        }

    @Test
    fun `app-start invoke stashes the recovered handoff under its own chat`() =
        runTest {
            val otherChat = ChatId("other")
            val steerId = SteerId("steer-other")
            val port = FakeTurnSteerPort()
            assertTrue(
                port.insertPending(
                    pendingRow(
                        id = steerId,
                        verbatim = "belongs elsewhere",
                        rowChatId = otherChat,
                        rowAssistantMessageId = MessageId("other-assistant"),
                    ),
                ),
            )
            val messages = FakeMessagePort()
            val registry = TurnSessionRegistry()
            val useCase = useCase(port, messages, registry)

            val result = useCase(null)

            assertEquals(1, result.degradedSteerCount)
            assertEquals(listOf(steerId), registry.pendingDegradedHandoffs(otherChat).map { it.id })
            assertTrue(registry.pendingDegradedHandoffs(chatId).isEmpty())
        }

    @Test
    fun `invoke does not stash a degraded row owned by a live session`() =
        runTest {
            val steerId = SteerId("steer-live")
            val port = FakeTurnSteerPort()
            val row = pendingRow(steerId, "still owned")
            assertTrue(port.insertPending(row))
            assertTrue(port.transition(row.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN), SteerPhase.PENDING))
            val messages = FakeMessagePort()
            MessagePortSteerHandoffWriter(messages, TestClock()).savePlainUserMessage(chatId, steerId, row.verbatim)
            val chatPort = FakeChatPort()
            val registry = TurnSessionRegistry()
            val factory =
                TurnSessionFactory(
                    chatPort = chatPort,
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    clock = TestClock(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    messagePort = messages,
                    extractedUrlTracker = FakeExtractedUrlTracker(),
                )
            factory.steerPort = port
            val session =
                factory.start(
                    mode = Mode.DEFAULT,
                    key = ActiveChatTurnKey(chatId, assistantMessageId),
                    userMessageId = MessageId("user"),
                    primaryModelType = ModelType.DEFAULT,
                )
            session.start()
            registry.register(session)
            val useCase = useCase(port, messages, registry, chatPort)

            val result = useCase(chatId)

            assertEquals(0, result.degradedSteerCount)
            assertTrue(registry.pendingDegradedHandoffs(chatId).isEmpty())
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)
        }

    // ENC-1265 Fix6: a recovery check that fails after the sweep passed
    // records a typed failure in this invoke's outcome. The healthy row
    // still recovers and stashes, and no fresh degrade is counted.
    @Test
    fun `a failed recovery records a typed failure and other rows still stash`() =
        runTest {
            val badId = SteerId("steer-bad")
            val goodId = SteerId("steer-good")
            val port = FakeTurnSteerPort()
            seedSavedDegradedRow(port, badId, "bad row", MessageId("assistant-bad"))
            seedSavedDegradedRow(port, goodId, "good row", MessageId("assistant-good"))
            val messages = FakeMessagePort()
            val realWriter = MessagePortSteerHandoffWriter(messages, TestClock())
            realWriter.savePlainUserMessage(chatId, badId, "bad row")
            realWriter.savePlainUserMessage(chatId, goodId, "good row")
            // The sweep's existence check (call 1) passes; the recovery
            // check (call 2) throws for the bad row only.
            val failing = FailSecondExistsPort(realWriter, badId)
            val registry = TurnSessionRegistry()
            val useCase = useCase(port, messages, registry, FakeChatPort(), failing)

            val result = useCase(chatId)

            assertEquals(0, result.degradedSteerCount)
            assertTrue(result.degradedHandoffs.isEmpty())
            assertEquals(listOf(badId), result.steerHandoffFailures.map { it.steerId })
            assertSame(failing.failure, result.steerHandoffFailures.single().cause)
            assertEquals(listOf(goodId), registry.pendingDegradedHandoffs(chatId).map { it.id })
            assertEquals(2, messages.messages().size)
        }

    private suspend fun seedSavedDegradedRow(
        port: FakeTurnSteerPort,
        id: SteerId,
        verbatim: String,
        rowAssistantMessageId: MessageId,
    ) {
        val row = pendingRow(id, verbatim, rowAssistantMessageId = rowAssistantMessageId)
        assertTrue(port.insertPending(row))
        assertTrue(port.transition(row.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN), SteerPhase.PENDING))
    }

    private fun pendingRow(
        id: SteerId,
        verbatim: String,
        rowChatId: ChatId = chatId,
        rowAssistantMessageId: MessageId = assistantMessageId,
    ): SteerRow =
        SteerRow(
            id = id,
            assistantMessageId = rowAssistantMessageId,
            chatId = rowChatId,
            phase = SteerPhase.PENDING,
            verbatim = verbatim,
            ordinal = SteerRowText.UNPLACED_ORDINAL,
        )

    private fun useCase(
        port: FakeTurnSteerPort,
        messages: FakeMessagePort,
        registry: TurnSessionRegistry,
        chatPort: FakeChatPort = FakeChatPort(),
        steerHandoffPort: SteerHandoffPort? = null,
    ): ReconcileDeadTurnsUseCase =
        ReconcileDeadTurnsUseCase(
            chatPort = chatPort,
            turnSessionRegistry = registry,
            steerPort = port,
            steerHandoff = steerHandoffPort ?: MessagePortSteerHandoffWriter(messages, TestClock()),
        )
}

/** Fails the second `plainMessageExists` call for `target` (ENC-1265 Fix6). */
private class FailSecondExistsPort(
    private val inner: SteerHandoffPort,
    private val target: SteerId,
) : SteerHandoffPort {
    val failure: Throwable = IllegalStateException("exists check down")
    private val calls = mutableMapOf<SteerId, Int>()

    override suspend fun savePlainUserMessage(
        chatId: ChatId,
        steerId: SteerId,
        verbatim: String,
    ) = inner.savePlainUserMessage(chatId, steerId, verbatim)

    override suspend fun plainMessageExists(steerId: SteerId): Boolean {
        val call = (calls[steerId] ?: 0) + 1
        calls[steerId] = call
        if (steerId == target && call == 2) throw failure
        return inner.plainMessageExists(steerId)
    }
}
