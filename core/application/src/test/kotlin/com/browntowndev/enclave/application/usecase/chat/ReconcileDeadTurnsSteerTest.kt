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
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.model.chat.SteerRowText
import com.browntowndev.enclave.domain.model.chat.SteerSubmitResult
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReconcileDeadTurnsSteerTest {
    private val chatId = ChatId("chat")
    private val assistantMessageId = MessageId("assistant")

    @Test
    fun `reconcile degrades an orphaned pending steer exactly once into a plain user message`() =
        runTest {
            val steerId = SteerId("steer-1")
            val verbatim = "still here\nplease"
            val port = FakeTurnSteerPort()
            assertTrue(port.insertPending(pendingRow(steerId, verbatim)))
            val messages = FakeMessagePort()
            val useCase = useCase(port, messages)

            assertEquals(1, useCase(chatId))

            val saved = messages.messages().single()
            assertEquals(MessageId(steerId.value), saved.id)
            assertEquals(chatId, saved.chatId)
            assertEquals(verbatim, saved.content.text)
            assertEquals(Role.USER, saved.role)
            assertEquals(MessageState.COMPLETE, saved.messageState)
            assertFalse(saved.content.text.contains(SteeringEnvelope.MARKER))
            val handoff = useCase.degradedHandoffs.single()
            assertEquals(verbatim, handoff.plainUserText)
            assertEquals(MessageId(steerId.value), handoff.userMessageId)
            assertTrue(handoff.sendImmediately)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)

            assertEquals(0, useCase(chatId))
            assertEquals(1, messages.messages().size)
            assertTrue(useCase.degradedHandoffs.isEmpty())
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)
        }

    @Test
    fun `reconcile leaves a pending steer owned by a live session pending`() =
        runTest {
            val port = FakeTurnSteerPort()
            val messages = FakeMessagePort()
            val chatPort = FakeChatPort()
            val registry = TurnSessionRegistry()
            chatPort.seedMessages(
                listOf(
                    Message(
                        id = assistantMessageId,
                        chatId = chatId,
                        content = Content("partial"),
                        role = Role.ASSISTANT,
                        messageState = MessageState.PROCESSING,
                    ),
                ),
            )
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
            val submitted = session.submitSteer("stay pending")
            check(submitted is SteerSubmitResult.Accepted)
            val useCase =
                ReconcileDeadTurnsUseCase(
                    chatPort = chatPort,
                    turnSessionRegistry = registry,
                    steerPort = port,
                    steerHandoff = MessagePortSteerHandoffWriter(messages, TestClock()),
                )

            assertEquals(0, useCase(chatId))

            assertEquals(SteerPhase.PENDING, port.load(submitted.row.id)?.phase)
            assertTrue(messages.messages().isEmpty())
            assertEquals(MessageState.PROCESSING, chatPort.messages().single().messageState)
            assertTrue(chatPort.updateMessageStateCalls.isEmpty())
        }

    @Test
    fun `reconcile of one chat leaves another chat's orphaned steer pending`() =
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
            val useCase = useCase(port, messages)

            assertEquals(0, useCase(chatId))

            assertEquals(SteerPhase.PENDING, port.load(steerId)?.phase)
            assertTrue(messages.messages().isEmpty())
            assertTrue(useCase.degradedHandoffs.isEmpty())
        }

    @Test
    fun `app start reconcile degrades an orphan whose chat is not the open chat`() =
        runTest {
            val otherChat = ChatId("other")
            val steerId = SteerId("steer-other")
            val verbatim = "belongs elsewhere"
            val port = FakeTurnSteerPort()
            assertTrue(
                port.insertPending(
                    pendingRow(
                        id = steerId,
                        verbatim = verbatim,
                        rowChatId = otherChat,
                        rowAssistantMessageId = MessageId("other-assistant"),
                    ),
                ),
            )
            val messages = FakeMessagePort()
            val useCase = useCase(port, messages)

            assertEquals(1, useCase(null))

            val saved = messages.messages().single()
            assertEquals(otherChat, saved.chatId)
            assertEquals(verbatim, saved.content.text)
            assertEquals(Role.USER, saved.role)
            assertFalse(saved.content.text.contains(SteeringEnvelope.MARKER))
            assertTrue(useCase.degradedHandoffs.single().sendImmediately)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)
        }

    // Chomp F1: a claim whose save never landed (process death between the
    // DEGRADED claim and the plain save) is presented by reconcile through
    // the production path and resumes exactly once.
    @Test
    fun `reconcile resumes a degraded row whose plain save never landed`() =
        runTest {
            val steerId = SteerId("steer-1")
            val port = FakeTurnSteerPort()
            val row = pendingRow(steerId, "claimed then crashed")
            assertTrue(port.insertPending(row))
            assertTrue(port.transition(row.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN), SteerPhase.PENDING))
            val messages = FakeMessagePort()
            val useCase = useCase(port, messages)

            assertEquals(1, useCase(chatId))

            val saved = messages.messages().single()
            assertEquals("claimed then crashed", saved.content.text)
            assertEquals(Role.USER, saved.role)
            assertEquals(MessageState.COMPLETE, saved.messageState)
            val handoff = useCase.degradedHandoffs.single()
            assertEquals("claimed then crashed", handoff.plainUserText)
            assertTrue(handoff.sendImmediately)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)

            assertEquals(0, useCase(chatId))
            assertTrue(useCase.degradedHandoffs.isEmpty())
            assertEquals(1, messages.messages().size)
        }

    @Test
    fun `reconcile leaves a degraded row owned by a live session for that session`() =
        runTest {
            val steerId = SteerId("steer-live")
            val port = FakeTurnSteerPort()
            val row = pendingRow(steerId, "still owned")
            assertTrue(port.insertPending(row))
            assertTrue(port.transition(row.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN), SteerPhase.PENDING))
            val messages = FakeMessagePort()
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
            val useCase =
                ReconcileDeadTurnsUseCase(
                    chatPort = chatPort,
                    turnSessionRegistry = registry,
                    steerPort = port,
                    steerHandoff = MessagePortSteerHandoffWriter(messages, TestClock()),
                )

            assertEquals(0, useCase(chatId))

            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)
            assertTrue(messages.messages().isEmpty())
            assertTrue(useCase.degradedHandoffs.isEmpty())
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
    ): ReconcileDeadTurnsUseCase =
        ReconcileDeadTurnsUseCase(
            chatPort = FakeChatPort(),
            turnSessionRegistry = TurnSessionRegistry(),
            steerPort = port,
            steerHandoff = MessagePortSteerHandoffWriter(messages, TestClock()),
        )
}
