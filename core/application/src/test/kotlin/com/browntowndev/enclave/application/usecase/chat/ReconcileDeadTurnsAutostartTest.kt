package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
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
    ): ReconcileDeadTurnsUseCase =
        ReconcileDeadTurnsUseCase(
            chatPort = chatPort,
            turnSessionRegistry = registry,
            steerPort = port,
            steerHandoff = MessagePortSteerHandoffWriter(messages, TestClock()),
        )
}
