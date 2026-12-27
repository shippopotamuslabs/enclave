package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FatalTestError
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.TurnFailureKind
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.chat.TurnPhaseDropReason
import com.browntowndev.enclave.domain.model.chat.TurnPhaseEvent
import com.browntowndev.enclave.domain.model.chat.TurnPhaseTransition
import com.browntowndev.enclave.domain.model.chat.TurnStage
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class TurnSessionTest {
    private val chatId = ChatId("chat")
    private val userMessageId = MessageId("user")
    private val assistantMessageId = MessageId("assistant")
    private val key = ActiveChatTurnKey(chatId, assistantMessageId)

    @Test
    fun `start creates PROCESSING row and publishes Active snapshot`() =
        runTest {
            val chatPort = FakeChatPort()
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val session = session(mode = Mode.COUNCIL, chatPort = chatPort, snapshotPort = snapshotPort)

            session.start()

            assertEquals(1, chatPort.createAssistantMessageCalls.size)
            val createdRow = chatPort.messages().single()
            assertEquals(MessageState.PROCESSING, createdRow.messageState)
            assertEquals(TurnPhase.Active(TurnStage.LOADING), session.phaseFor(createdRow.id))
            val published = snapshotPort.publishes.last().second
            val publishedSnapshot = published.messages.getValue(createdRow.id)
            assertFalse(publishedSnapshot.isComplete)
            assertEquals(MessageState.ENGINE_LOADING, publishedSnapshot.messageState)
        }

    @Test
    fun `persist Exception on finish settles NotSaved and still publishes terminal snapshot`() =
        runTest {
            val chatPort = FakeChatPort().apply { persistTurnMessagesFailure = IllegalStateException("db write failed") }
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val session = session(chatPort = chatPort, snapshotPort = snapshotPort)

            session.start()
            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            assertEquals(TurnPhase.Terminal(TurnOutcome.NotSaved), session.phaseFor(assistantMessageId))
            val published = snapshotPort.publishes.last().second.messages.getValue(assistantMessageId)
            assertTrue(published.isComplete)
            assertTrue(published.completedButNotSaved)
            assertEquals("answer", published.content)
        }

    @Test
    fun `persist Error on finish settles NotSaved and still publishes terminal snapshot`() =
        runTest {
            val chatPort = FakeChatPort().apply { persistTurnMessagesFailure = FatalTestError(4) }
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val session = session(chatPort = chatPort, snapshotPort = snapshotPort)

            session.start()
            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            assertEquals(TurnPhase.Terminal(TurnOutcome.NotSaved), session.phaseFor(assistantMessageId))
            val published = snapshotPort.publishes.last().second.messages.getValue(assistantMessageId)
            assertTrue(published.isComplete)
            assertTrue(published.completedButNotSaved)
        }

    @Test
    fun `stream ending without terminal event settles Failed StreamEndedWithoutTerminal`() =
        runTest {
            val session = session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
            session.start()

            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("partial", ModelType.DEFAULT))
            }

            assertEquals(
                TurnPhase.Terminal(TurnOutcome.Failed(TurnFailureKind.StreamEndedWithoutTerminal)),
                session.phaseFor(assistantMessageId),
            )
        }

    @Test
    fun `driver exception settles Failed with classified kind and rethrows`() =
        runTest {
            val session = session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
            session.start()
            val failure = IllegalStateException("driver blew up")

            val thrown =
                assertThrows<IllegalStateException> {
                    session.execute {
                        applyGenerationState(MessageGenerationState.GeneratingText("partial", ModelType.DEFAULT))
                        throw failure
                    }
                }

            assertSame(failure, thrown)
            val outcome = (session.phaseFor(assistantMessageId) as TurnPhase.Terminal).outcome as TurnOutcome.Failed
            assertEquals(TurnFailureKind.Classified(ChatInferenceFailureKind.UNKNOWN), outcome.failureKind)
        }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `driver cancellation settles Cancelled`() =
        runTest {
            val session = session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
            session.start()

            val deferred =
                async {
                    session.execute { awaitCancellation() }
                }
            runCurrent()
            deferred.cancel()
            deferred.join()

            assertTrue(deferred.isCancelled)
            assertEquals(TurnPhase.Terminal(TurnOutcome.Cancelled), session.phaseFor(assistantMessageId))
        }

    @Test
    fun `late event after terminal is dropped and logged`() =
        runTest {
            val droppedSeen = mutableListOf<TurnPhaseTransition.Dropped>()
            val session =
                session(
                    chatPort = FakeChatPort(),
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    onDropped = { droppedSeen += it },
                )
            session.start()
            session.execute {
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            session.offer(assistantMessageId, TurnPhaseEvent.AdvanceTo(TurnStage.GENERATING))

            assertEquals(TurnPhase.Terminal(TurnOutcome.Finished), session.phaseFor(assistantMessageId))
            assertEquals(1, droppedSeen.size)
            assertEquals(TurnPhaseDropReason.TERMINAL_PHASE, droppedSeen.single().reason)
            assertEquals(droppedSeen, session.droppedEventsSnapshot)
        }

    @Test
    fun `stage regression is dropped and logged without moving the phase`() =
        runTest {
            val droppedSeen = mutableListOf<TurnPhaseTransition.Dropped>()
            val session =
                session(
                    chatPort = FakeChatPort(),
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    onDropped = { droppedSeen += it },
                )
            session.start()
            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
                // Tool-loop shape: THINKING after GENERATING must not regress the phase.
                applyGenerationState(MessageGenerationState.ThinkingLive("again", ModelType.DEFAULT))
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            assertEquals(TurnPhase.Terminal(TurnOutcome.Finished), session.phaseFor(assistantMessageId))
            assertEquals(listOf(TurnPhaseDropReason.STAGE_REGRESSION), droppedSeen.map { it.reason })
        }

    @Test
    fun `registry cancel touches only its own key`() =
        runTest {
            val registry = TurnSessionRegistry()
            val sessionA = session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
            val snapshotPortB = FakeActiveChatTurnSnapshotPort()
            val keyB = ActiveChatTurnKey(chatId, MessageId("assistant-b"))
            val sessionB =
                session(
                    chatPort = FakeChatPort(),
                    snapshotPort = snapshotPortB,
                    keyOverride = keyB,
                )
            sessionA.start()
            sessionB.start()
            registry.register(sessionA)
            registry.register(sessionB)
            val publishesBBefore = snapshotPortB.publishes.size

            registry.cancel(key)

            assertEquals(TurnPhase.Terminal(TurnOutcome.Cancelled), sessionA.phaseFor(assistantMessageId))
            assertEquals(TurnPhase.Active(TurnStage.LOADING), sessionB.phaseFor(keyB.assistantMessageId))
            assertEquals(publishesBBefore, snapshotPortB.publishes.size)
        }

    @Test
    fun `whole-turn terminal settle persists all messages in one call`() =
        runTest {
            val chatPort = FakeChatPort()
            val session =
                session(
                    mode = Mode.COUNCIL,
                    chatPort = chatPort,
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    primaryModelType = ModelType.DRAFT_ONE,
                )
            session.start()

            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("one", ModelType.DRAFT_ONE))
                applyGenerationState(MessageGenerationState.GeneratingText("two", ModelType.DRAFT_TWO))
            }

            assertEquals(1, chatPort.persistTurnMessagesCalls.size)
            assertEquals(2, chatPort.persistTurnMessagesCalls.single().size)
        }

    private fun session(
        chatPort: FakeChatPort,
        snapshotPort: FakeActiveChatTurnSnapshotPort,
        mode: Mode = Mode.DEFAULT,
        primaryModelType: ModelType = ModelType.DEFAULT,
        keyOverride: ActiveChatTurnKey = key,
        onDropped: (TurnPhaseTransition.Dropped) -> Unit = {},
    ): TurnSession {
        val factory =
            TurnSessionFactory(
                chatPort = chatPort,
                snapshotPort = snapshotPort,
                clock = SystemClock(),
            )
        return factory.start(
            mode = mode,
            key = keyOverride,
            userMessageId = userMessageId,
            primaryModelType = primaryModelType,
            onDropped = onDropped,
        )
    }
}
