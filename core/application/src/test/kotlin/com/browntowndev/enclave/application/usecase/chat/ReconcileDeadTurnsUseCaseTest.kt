package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.SystemClock
import java.util.Date
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReconcileDeadTurnsUseCaseTest {
    private val chatId = ChatId("chat")
    private val primaryId = MessageId("assistant-primary")
    private val seatId = MessageId("assistant-seat")

    private fun assistant(
        id: MessageId,
        state: MessageState,
        content: String = "partial",
    ): Message =
        Message(
            id = id,
            chatId = chatId,
            content = Content(content),
            role = Role.ASSISTANT,
            messageState = state,
        )

    private fun liveSession(
        chatPort: FakeChatPort,
        registry: TurnSessionRegistry,
        primaryModelType: ModelType = ModelType.DEFAULT,
    ): TurnSession {
        val factory =
            TurnSessionFactory(
                chatPort = chatPort,
                snapshotPort = FakeActiveChatTurnSnapshotPort(),
                clock = SystemClock(),
                embeddingEngine = FakeEmbeddingEngine(),
                messagePort = FakeMessagePort(),
                extractedUrlTracker = FakeExtractedUrlTracker(),
            )
        return factory.start(
            mode = com.browntowndev.enclave.domain.model.chat.Mode.COUNCIL,
            key = ActiveChatTurnKey(chatId, primaryId),
            userMessageId = MessageId("user"),
            primaryModelType = primaryModelType,
        ).also { session ->
            registry.register(session)
        }
    }

    private fun useCase(
        chatPort: FakeChatPort,
        registry: TurnSessionRegistry,
    ): ReconcileDeadTurnsUseCase =
        ReconcileDeadTurnsUseCase(
            chatPort = chatPort,
            turnSessionRegistry = registry,
            steerPort = MemoryTurnSteerPort(),
            steerHandoff = NoopSteerHandoffWriter,
        )

    @Test
    fun `chat open reconciles a persist-crashed PROCESSING row and keeps its content`() =
        runTest {
            val chatPort = FakeChatPort()
            chatPort.seedMessages(listOf(assistant(primaryId, MessageState.PROCESSING, "kept text")))
            val useCase = useCase(chatPort, TurnSessionRegistry())

            val result = useCase(chatId)

            assertEquals(1, result.reconciledTurns)
            assertEquals(0, result.degradedSteerCount)
            assertEquals(0, result.steerHandoffFailureCount)
            assertEquals(1, result.totalReconciled)
            val row = chatPort.messages().single { it.id == primaryId }
            assertEquals(MessageState.FAILED, row.messageState)
            assertEquals("INTERRUPTED", row.failureKind)
            assertEquals("kept text", row.content.text)
        }

    @Test
    fun `process-death variant - empty registry reconciles every dead row in the chat`() =
        runTest {
            val chatPort = FakeChatPort()
            chatPort.seedMessages(
                listOf(
                    assistant(primaryId, MessageState.THINKING),
                    assistant(seatId, MessageState.GENERATING),
                    assistant(MessageId("done"), MessageState.COMPLETE),
                    Message(
                        id = MessageId("user-row"),
                        chatId = chatId,
                        content = Content("question"),
                        role = Role.USER,
                        messageState = MessageState.PROCESSING,
                    ),
                ),
            )
            val useCase = useCase(chatPort, TurnSessionRegistry())

            val result = useCase(chatId)

            assertEquals(2, result.reconciledTurns)
            assertEquals(0, result.degradedSteerCount)
            assertEquals(
                listOf(primaryId to MessageState.FAILED, seatId to MessageState.FAILED),
                chatPort.updateMessageStateCalls,
            )
            assertEquals(
                MessageState.PROCESSING,
                chatPort.messages().single { it.id == MessageId("user-row") }.messageState,
            )
        }

    @Test
    fun `killed-service variant - service session gone from registry, row reconciles on next open`() =
        runTest {
            val chatPort = FakeChatPort()
            chatPort.seedMessages(listOf(assistant(primaryId, MessageState.PROCESSING)))
            // No session was ever registered in this process: the
            // background service turn is dead and registry emptiness decides.
            val useCase = useCase(chatPort, TurnSessionRegistry())

            assertEquals(1, useCase(chatId).reconciledTurns)
            assertEquals(MessageState.FAILED, chatPort.messages().single().messageState)
        }

    @Test
    fun `row 14 - a NotSaved PROCESSING row reconciles on next open`() =
        runTest {
            val chatPort = FakeChatPort()
            chatPort.seedMessages(listOf(assistant(primaryId, MessageState.PROCESSING, "")))
            val useCase = useCase(chatPort, TurnSessionRegistry())

            assertEquals(1, useCase(chatId).reconciledTurns)
            assertEquals(
                listOf(primaryId to MessageState.FAILED),
                chatPort.updateMessageStateCalls,
            )
        }

    @Test
    fun `a row whose session is live is never touched`() =
        runTest {
            val chatPort = FakeChatPort()
            val registry = TurnSessionRegistry()
            val session = liveSession(chatPort, registry)
            session.start()
            chatPort.seedMessages(listOf(assistant(primaryId, MessageState.PROCESSING)))
            val useCase = useCase(chatPort, registry)

            assertEquals(0, useCase(chatId).reconciledTurns)
            assertTrue(chatPort.updateMessageStateCalls.isEmpty())
        }

    @Test
    fun `council rows reconcile message by message - live sibling untouched, dead seat reconciled`() =
        runTest {
            val chatPort = FakeChatPort()
            val registry = TurnSessionRegistry()
            val session = liveSession(chatPort, registry, primaryModelType = ModelType.DRAFT_ONE)
            session.start()
            session.applyGenerationState(
                MessageGenerationState.GeneratingText("seat text", ModelType.DRAFT_TWO),
            )
            // The seat message id is the accumulator's id for DRAFT_TWO,
            // visible through the live session's phases.
            val seatMessageId = session.phasesSnapshot().keys.single { it != primaryId }
            chatPort.seedMessages(
                listOf(
                    assistant(primaryId, MessageState.PROCESSING),
                    assistant(seatMessageId, MessageState.GENERATING),
                    assistant(seatId, MessageState.PROCESSING),
                ),
            )
            val useCase = useCase(chatPort, registry)

            val result = useCase(chatId)

            assertEquals(1, result.reconciledTurns)
            assertEquals(listOf(seatId to MessageState.FAILED), chatPort.updateMessageStateCalls)
        }

    @Test
    fun `a session registering between recheck and write restores the row and is not counted`() =
        runTest {
            val chatPort = FakeChatPort()
            val registry = TurnSessionRegistry()
            chatPort.seedMessages(listOf(assistant(primaryId, MessageState.PROCESSING)))
            // Simulate the race: the COMPLETE write lands, then a session
            // registers for the row before the reconciler finishes.
            var registered = false
            chatPort.updateMessageStateHook = { _, state ->
                if (state == MessageState.FAILED && !registered) {
                    registered = true
                    liveSession(chatPort, registry)
                }
            }
            val useCase = useCase(chatPort, registry)

            val result = useCase(chatId)

            assertEquals(0, result.reconciledTurns)
            assertEquals(0, result.degradedSteerCount)
            assertEquals(
                MessageState.PROCESSING,
                chatPort.messages().single { it.id == primaryId }.messageState,
            )
            assertEquals(
                listOf(primaryId to MessageState.FAILED, primaryId to MessageState.PROCESSING),
                chatPort.updateMessageStateCalls,
            )
        }

    @Test
    fun `durable FAILED and CANCELLED rows are never touched`() =
        runTest {
            val chatPort = FakeChatPort()
            chatPort.seedMessages(
                listOf(
                    assistant(primaryId, MessageState.FAILED),
                    assistant(seatId, MessageState.CANCELLED),
                ),
            )
            val useCase = useCase(chatPort, TurnSessionRegistry())

            assertEquals(0, useCase(chatId).reconciledTurns)
            assertTrue(chatPort.updateMessageStateCalls.isEmpty())
        }

    @Test
    fun `app start with null chat id reconciles dead rows across chats`() =
        runTest {
            val chatPort = FakeChatPort()
            val otherChat = ChatId("other-chat")
            chatPort.seedChats(
                listOf(
                    Chat(id = chatId, name = "one", created = Date(), lastModified = Date()),
                    Chat(id = otherChat, name = "two", created = Date(), lastModified = Date()),
                ),
            )
            chatPort.seedMessages(
                listOf(
                    assistant(primaryId, MessageState.PROCESSING),
                    Message(
                        id = MessageId("other-dead"),
                        chatId = otherChat,
                        content = Content("partial"),
                        role = Role.ASSISTANT,
                        messageState = MessageState.PROCESSING,
                    ),
                ),
            )
            val useCase = useCase(chatPort, TurnSessionRegistry())

            val result = useCase()

            assertEquals(2, result.reconciledTurns)
            assertEquals(0, result.degradedSteerCount)
            assertTrue(result.degradedHandoffs.isEmpty())
            assertTrue(result.steerHandoffFailures.isEmpty())
        }

    // ENC-1319: a tool call suspended on the permission popup lives inside
    // the registered live session (RUNNING call, session registered for the
    // whole execute). The reconciler must leave that turn untouched; the
    // approval-wait is the live-session state, not a parallel one.
    @Test
    fun `approval-waiting live turn survives a reconciler pass untouched`() =
        runTest {
            val chatPort = FakeChatPort()
            val registry = TurnSessionRegistry()
            val session = liveSession(chatPort, registry)
            session.start()
            chatPort.seedMessages(listOf(assistant(primaryId, MessageState.PROCESSING)))
            val useCase = useCase(chatPort, registry)

            assertEquals(0, useCase(chatId).reconciledTurns)
            assertTrue(chatPort.updateMessageStateCalls.isEmpty())
            assertEquals(
                MessageState.PROCESSING,
                chatPort.messages().single { it.id == primaryId }.messageState,
            )
        }
}
