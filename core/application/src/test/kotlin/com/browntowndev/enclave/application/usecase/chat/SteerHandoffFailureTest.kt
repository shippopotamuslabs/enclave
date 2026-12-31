package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeTurnSteerPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerSubmitResult
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

// ENC-1223: a failed turn-end degrade is a typed partial. The settle still
// commits, the failure stays visible with its cause through
// steerHandoffFailures, the claimed row stays DEGRADED and resumable, and
// cancellation
// still propagates with no failure recorded.
class SteerHandoffFailureTest {
    private val chatId = ChatId("chat")
    private val assistantMessageId = MessageId("assistant")
    private val key = ActiveChatTurnKey(chatId, assistantMessageId)

    @Test
    fun `a failed degrade keeps its cause visible, commits the settle, and retries clean`() =
        runTest {
            val port = FakeTurnSteerPort()
            val chatPort = FakeChatPort()
            val inner = FakeMessagePort()
            val failing = FailOnceSavePort(inner)
            val session = started(port, chatPort, failing)
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            val submitted = session.submitSteer("keep me") as SteerSubmitResult.Accepted
            val diskError = IllegalStateException("disk")
            failing.failure = diskError

            session.cancel()

            assertEquals(TurnPhase.Terminal(TurnOutcome.Cancelled), session.phaseFor(assistantMessageId))
            assertEquals(1, chatPort.persistTurnMessagesCalls.size)
            val failure = session.steerHandoffFailures().single()
            assertEquals(submitted.row.id, failure.steerId)
            assertSame(diskError, failure.cause)
            // DEGRADED, not PENDING (Chomp F2/F8): no rollback to PENDING;
            // the second cancel below resumes the claimed row.
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(submitted.row.id)?.phase)
            assertTrue(inner.messages().isEmpty())
            assertTrue(session.degradedHandoffs().isEmpty())

            session.cancel()

            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(submitted.row.id)?.phase)
            assertEquals("keep me", inner.messages().single().content.text)
            assertEquals(1, session.degradedHandoffs().size)
            assertEquals(listOf(failure), session.steerHandoffFailures())
        }

    @Test
    fun `the handoff result is Degraded on success and NoPending with nothing pending`() =
        runTest {
            val port = FakeTurnSteerPort()
            val inner = FakeMessagePort()
            val session = started(port, FakeChatPort(), inner)
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            assertEquals(SteerHandoffResult.NoPending, session.handoffPendingSteerOnTurnEnd())

            session.submitSteer("send next")
            val result = session.handoffPendingSteerOnTurnEnd()

            assertTrue(result is SteerHandoffResult.Degraded)
            assertEquals(listOf("send next"), (result as SteerHandoffResult.Degraded).handoffs.map { it.plainUserText })
            assertEquals(SteerHandoffResult.NoPending, session.handoffPendingSteerOnTurnEnd())
            assertEquals("send next", inner.messages().single().content.text)
        }

    // Leaves the row DEGRADED now, not rolled back to PENDING (Chomp F2/F8):
    // a resume can finish the save from the claimed row.
    @Test
    fun `cancellation during the save rethrows, records no failure, and leaves the row degraded`() =
        runTest {
            val port = FakeTurnSteerPort()
            val inner = FakeMessagePort()
            val entered = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val session = started(port, FakeChatPort(), GatedSavePort(inner, entered, gate))
            session.start()
            val submitted = session.submitSteer("keep me") as SteerSubmitResult.Accepted

            val running = async { session.handoffPendingSteerOnTurnEnd() }
            entered.await()
            running.cancel()

            assertThrows<CancellationException> { running.await() }
            assertTrue(session.steerHandoffFailures().isEmpty())
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(submitted.row.id)?.phase)
            assertTrue(inner.messages().isEmpty())
        }

    private fun started(
        steerPort: FakeTurnSteerPort,
        chatPort: FakeChatPort,
        messagePort: MessagePort,
    ): TurnSession {
        val factory =
            TurnSessionFactory(
                chatPort = chatPort,
                snapshotPort = FakeActiveChatTurnSnapshotPort(),
                clock = SystemClock(),
                embeddingEngine = FakeEmbeddingEngine(),
                messagePort = messagePort,
                extractedUrlTracker = FakeExtractedUrlTracker(),
            )
        factory.steerPort = steerPort
        return factory.start(
            mode = Mode.DEFAULT,
            key = key,
            userMessageId = MessageId("user"),
            primaryModelType = ModelType.DEFAULT,
        )
    }

    private class FailOnceSavePort(
        private val delegate: FakeMessagePort,
    ) : MessagePort by delegate {
        var failure: Throwable? = null

        override suspend fun saveMessage(message: Message): MessageId {
            val armed = failure
            if (armed != null) {
                failure = null
                throw armed
            }
            return delegate.saveMessage(message)
        }
    }

    private class GatedSavePort(
        private val delegate: FakeMessagePort,
        private val entered: CompletableDeferred<Unit>,
        private val gate: CompletableDeferred<Unit>,
    ) : MessagePort by delegate {
        override suspend fun saveMessage(message: Message): MessageId {
            if (message.role == Role.USER) {
                entered.complete(Unit)
                gate.await()
            }
            return delegate.saveMessage(message)
        }
    }
}
