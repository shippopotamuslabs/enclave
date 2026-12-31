package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.core.testing.FakeTurnSteerPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.model.chat.SteerRowText
import com.browntowndev.enclave.domain.model.chat.SteerSubmitResult
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class QueuedSteerObservationTest {
    private val chatId = defaultChatId
    private val assistantMessageId = defaultAssistantMessageId

    @Test
    fun `adopting a stored pending steer publishes it in the queue`() =
        runTest {
            val port = FakeTurnSteerPort()
            port.insertPending(pendingRow("restored"))
            val session = started(port)
            session.start()
            assertEquals(
                listOf("restored" to false),
                session.observeQueue().value.map { queued -> queued.row.verbatim to queued.held },
            )
        }

    @Test
    fun `consume clears the queue`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            val accepted = session.submitSteer("once") as SteerSubmitResult.Accepted
            assertEquals(listOf("once"), session.observeQueue().value.map { queued -> queued.row.verbatim })
            session.consumePendingAtBoundary()
            assertTrue(session.observeQueue().value.isEmpty())
            assertEquals(accepted.row.id, session.consumedSteers().single().id)
        }

    @Test
    fun `retract clears the queue`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            val accepted = session.submitSteer("edit me") as SteerSubmitResult.Accepted
            assertEquals(SteerPhase.RETRACTED, session.retractSteer(accepted.row.id))
            assertTrue(session.observeQueue().value.isEmpty())
        }

    @Test
    fun `stop clears the queue and the handoff is a plain user message`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            session.submitSteer("next turn")
            session.cancel()
            assertTrue(session.observeQueue().value.isEmpty())
            val handoff = session.degradedHandoffs().single()
            assertEquals("next turn", handoff.plainUserText)
            assertTrue(handoff.sendImmediately)
            assertFalse(handoff.plainUserText.contains(SteeringEnvelope.MARKER))
        }

    @Test
    fun `the composer sees the queue for the registered chat and retracts by id once`() =
        runTest {
            val registry = TurnSessionRegistry()
            val composer = SteerComposerUseCase(registry)
            val session = started(FakeTurnSteerPort())
            val seen = mutableListOf<List<Pair<String, Boolean>>>()
            val job =
                backgroundScope.launch {
                    composer.observeQueue(chatId).collect { queue ->
                        seen += queue.map { queued -> queued.row.verbatim to queued.held }
                    }
                }
            runCurrent()
            registry.register(session)
            session.start()
            runCurrent()
            val accepted = session.submitSteer("keep the prefix") as SteerSubmitResult.Accepted
            runCurrent()
            assertEquals(listOf("keep the prefix" to false), seen.last())
            val other = mutableListOf<List<QueuedSteer>>()
            val otherJob =
                backgroundScope.launch { composer.observeQueue(ChatId("other")).collect { other += it } }
            runCurrent()
            assertTrue(other.all { queue -> queue.isEmpty() })
            assertEquals("keep the prefix", composer.retractSteer(chatId, accepted.row.id))
            runCurrent()
            assertTrue(seen.last().isEmpty())
            assertNull(composer.retractSteer(chatId, accepted.row.id))
            otherJob.cancel()
            job.cancel()
        }

    @Test
    fun `same key eviction switches queue observation to the new session`() =
        runTest {
            val registry = TurnSessionRegistry()
            val composer = SteerComposerUseCase(registry)
            // Distinct ports: a shared port would make the second session adopt the first row.
            val first = started(FakeTurnSteerPort())
            val second = started(FakeTurnSteerPort())
            val seen = mutableListOf<List<String>>()
            val job =
                backgroundScope.launch {
                    composer.observeQueue(chatId).collect { queue ->
                        seen += queue.map { queued -> queued.row.verbatim }
                    }
                }
            runCurrent()
            registry.register(first)
            first.start()
            runCurrent()
            first.submitSteer("first steer")
            runCurrent()
            assertEquals(listOf("first steer"), seen.last())
            registry.register(second)
            second.start()
            runCurrent()
            second.submitSteer("second steer")
            runCurrent()
            assertEquals(listOf("second steer"), seen.last())
            job.cancel()
        }

    @Test
    fun `retract after eviction acts on the observed session`() =
        runTest {
            val registry = TurnSessionRegistry()
            val composer = SteerComposerUseCase(registry)
            val first = started(FakeTurnSteerPort())
            val second = started(FakeTurnSteerPort())
            registry.register(first)
            first.start()
            first.submitSteer("first steer")
            registry.register(second)
            second.start()
            val accepted = second.submitSteer("second steer") as SteerSubmitResult.Accepted
            assertEquals("second steer", composer.retractSteer(chatId, accepted.row.id))
            assertEquals(SteerPhase.PENDING, first.pendingSteer()?.phase)
            assertTrue(second.observeQueue().value.isEmpty())
        }

    @Test
    fun `a fenced session does not retract its steer`() =
        runTest {
            val registry = TurnSessionRegistry()
            val first = started(FakeTurnSteerPort())
            val second = started(FakeTurnSteerPort())
            first.start()
            val accepted = first.submitSteer("keep me") as SteerSubmitResult.Accepted
            registry.register(first)
            registry.register(second)
            assertNull(first.retractSteer(accepted.row.id))
            assertEquals(SteerPhase.PENDING, first.pendingSteer()?.phase)
            assertEquals(
                listOf(accepted.row.id),
                first.observeQueue().value.map { queued -> queued.row.id },
            )
        }

    @Test
    fun `pending on a later-registered session emits and clears`() =
        runTest {
            val registry = TurnSessionRegistry()
            val composer = SteerComposerUseCase(registry)
            val first = started(FakeTurnSteerPort(), turnKey = ActiveChatTurnKey(chatId, MessageId("assistant-a")))
            val second = started(FakeTurnSteerPort(), turnKey = ActiveChatTurnKey(chatId, MessageId("assistant-b")))
            registry.register(first)
            registry.register(second)
            first.start()
            second.start()
            val seen = mutableListOf<List<String>>()
            val job =
                backgroundScope.launch {
                    composer.observeQueue(chatId).collect { queue ->
                        seen += queue.map { queued -> queued.row.verbatim }
                    }
                }
            runCurrent()
            second.submitSteer("later session steer")
            runCurrent()
            assertEquals(listOf("later session steer"), seen.last())
            second.consumePendingAtBoundary()
            runCurrent()
            assertTrue(seen.last().isEmpty())
            job.cancel()
        }

    // ENC-1355: the composer queue flow emits every pending steer FIFO with
    // held flags; hold, atomic edit-save, edit, and by-id retract re-emit.
    @Test
    fun `the composer queue flow emits FIFO items with held transitions`() =
        runTest {
            val registry = TurnSessionRegistry()
            val composer = SteerComposerUseCase(registry)
            val session = started(FakeTurnSteerPort())
            registry.register(session)
            session.start()
            val alpha = (session.submitSteer("alpha") as SteerSubmitResult.Accepted).row
            val bravo = (session.submitSteer("bravo") as SteerSubmitResult.Accepted).row

            val seen = mutableListOf<List<Pair<String, Boolean>>>()
            val job =
                backgroundScope.launch {
                    composer.observeQueue(chatId).collect { queue ->
                        seen += queue.map { queued -> queued.row.verbatim to queued.held }
                    }
                }
            runCurrent()
            assertEquals(listOf("alpha" to false, "bravo" to false), seen.last())

            assertTrue(composer.setSteerHeld(chatId, alpha.id, held = true))
            runCurrent()
            assertEquals(listOf("alpha" to true, "bravo" to false), seen.last())

            // Atomic edit-save: text changes and the hold releases together.
            assertTrue(composer.updateSteerTextAndRelease(chatId, alpha.id, "alpha edited"))
            runCurrent()
            assertEquals(listOf("alpha edited" to false, "bravo" to false), seen.last())

            assertTrue(composer.updateSteerText(chatId, bravo.id, "bravo edited"))
            runCurrent()
            assertEquals(listOf("alpha edited" to false, "bravo edited" to false), seen.last())

            assertEquals("bravo edited", composer.retractSteer(chatId, bravo.id))
            runCurrent()
            assertEquals(listOf("alpha edited" to false), seen.last())
            assertNull(composer.retractSteer(chatId, bravo.id))
            job.cancel()
        }

    // ENC-1355: a settled session can still hold a queued steer (drain stops
    // at the held head), but the live steerable session's queue wins.
    @Test
    fun `queue observation prefers the steerable session over a settled session holding a held steer`() =
        runTest {
            val registry = TurnSessionRegistry()
            val composer = SteerComposerUseCase(registry)
            val settled = started(FakeTurnSteerPort(), turnKey = ActiveChatTurnKey(chatId, MessageId("assistant-a")))
            val live = started(FakeTurnSteerPort(), turnKey = ActiveChatTurnKey(chatId, MessageId("assistant-b")))
            registry.register(settled)
            registry.register(live)
            settled.start()
            val heldRow = (settled.submitSteer("held in settled") as SteerSubmitResult.Accepted).row
            assertTrue(settled.holdSteer(heldRow.id))
            settled.applyGenerationState(MessageGenerationState.GeneratingText("partial", ModelType.DEFAULT))
            settled.execute {
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }
            live.start()
            live.submitSteer("live steer")

            val queue = composer.observeQueue(chatId).first()
            assertEquals(listOf("live steer"), queue.map { queued -> queued.row.verbatim })
            assertEquals(listOf(heldRow.id), settled.pendingSteers().map { it.id })
        }

    private fun pendingRow(verbatim: String): SteerRow =
        SteerRow(
            id = SteerId("steer-$verbatim"),
            assistantMessageId = assistantMessageId,
            chatId = chatId,
            phase = SteerPhase.PENDING,
            verbatim = verbatim,
            ordinal = SteerRowText.UNPLACED_ORDINAL,
        )
}
