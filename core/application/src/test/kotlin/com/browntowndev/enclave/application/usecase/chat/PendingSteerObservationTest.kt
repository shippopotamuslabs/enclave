package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.core.testing.FakeTurnSteerPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.model.chat.SteerRowText
import com.browntowndev.enclave.domain.model.chat.SteerSubmitResult
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PendingSteerObservationTest {
    private val chatId = defaultChatId
    private val assistantMessageId = defaultAssistantMessageId

    @Test
    fun `adopting a stored pending steer publishes its verbatim`() =
        runTest {
            val port = FakeTurnSteerPort()
            port.insertPending(pendingRow("restored"))
            val session = started(port)
            session.start()
            assertEquals("restored", session.observePendingSteer().value)
        }

    @Test
    fun `consume clears the pending verbatim`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            val accepted = session.submitSteer("once") as SteerSubmitResult.Accepted
            assertEquals("once", session.observePendingSteer().value)
            session.consumePendingAtBoundary()
            assertNull(session.observePendingSteer().value)
            assertEquals(accepted.row.id, session.consumedSteers().single().id)
        }

    @Test
    fun `retract clears the pending verbatim`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            val accepted = session.submitSteer("edit me") as SteerSubmitResult.Accepted
            assertEquals(SteerPhase.RETRACTED, session.retractSteer(accepted.row.id))
            assertNull(session.observePendingSteer().value)
        }

    @Test
    fun `stop clears the pending verbatim and the handoff is a plain user message`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            session.submitSteer("next turn")
            session.cancel()
            assertNull(session.observePendingSteer().value)
            val handoff = session.degradedHandoffs().single()
            assertEquals("next turn", handoff.plainUserText)
            assertTrue(handoff.sendImmediately)
            assertFalse(handoff.plainUserText.contains(SteeringEnvelope.MARKER))
        }

    @Test
    fun `the composer sees pending text for the registered chat and retracts it once`() =
        runTest {
            val registry = TurnSessionRegistry()
            val composer = SteerComposerUseCase(registry)
            val session = started(FakeTurnSteerPort())
            val seen = mutableListOf<String?>()
            val job = backgroundScope.launch { composer.observePending(chatId).collect { seen += it } }
            runCurrent()
            registry.register(session)
            session.start()
            runCurrent()
            session.submitSteer("keep the prefix")
            runCurrent()
            assertEquals("keep the prefix", seen.last())
            val other = mutableListOf<String?>()
            val otherJob = backgroundScope.launch { composer.observePending(ChatId("other")).collect { other += it } }
            runCurrent()
            assertTrue(other.all { it == null })
            assertEquals("keep the prefix", composer.retractPending(chatId))
            runCurrent()
            assertNull(seen.last())
            assertNull(composer.retractPending(chatId))
            otherJob.cancel()
            job.cancel()
        }

    @Test
    fun `same key eviction switches pending observation to the new session`() =
        runTest {
            val registry = TurnSessionRegistry()
            val composer = SteerComposerUseCase(registry)
            // Distinct ports: a shared port would make the second session adopt the first row.
            val first = started(FakeTurnSteerPort())
            val second = started(FakeTurnSteerPort())
            val seen = mutableListOf<String?>()
            val job = backgroundScope.launch { composer.observePending(chatId).collect { seen += it } }
            runCurrent()
            registry.register(first)
            first.start()
            runCurrent()
            first.submitSteer("first steer")
            runCurrent()
            assertEquals("first steer", seen.last())
            registry.register(second)
            second.start()
            runCurrent()
            second.submitSteer("second steer")
            runCurrent()
            assertEquals("second steer", seen.last())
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
            second.submitSteer("second steer")
            assertEquals("second steer", composer.retractPending(chatId))
            assertEquals(SteerPhase.PENDING, first.pendingSteer()?.phase)
            assertNull(second.observePendingSteer().value)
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
            val seen = mutableListOf<String?>()
            val job = backgroundScope.launch { composer.observePending(chatId).collect { seen += it } }
            runCurrent()
            second.submitSteer("later session steer")
            runCurrent()
            assertEquals("later session steer", seen.last())
            second.consumePendingAtBoundary()
            runCurrent()
            assertNull(seen.last())
            job.cancel()
        }

    // ENC-1355: the composer queue flow emits every pending steer FIFO with
    // held flags; hold, release, edit, and by-id retract re-emit in order.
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
            val job = backgroundScope.launch {
                composer.observeQueue(chatId).collect { queue ->
                    seen += queue.map { queued -> queued.row.verbatim to queued.held }
                }
            }
            runCurrent()
            assertEquals(listOf("alpha" to false, "bravo" to false), seen.last())

            assertTrue(composer.setSteerHeld(chatId, alpha.id, held = true))
            runCurrent()
            assertEquals(listOf("alpha" to true, "bravo" to false), seen.last())

            assertTrue(composer.setSteerHeld(chatId, alpha.id, held = false))
            runCurrent()
            assertEquals(listOf("alpha" to false, "bravo" to false), seen.last())

            assertTrue(composer.updateSteerText(chatId, alpha.id, "alpha edited"))
            runCurrent()
            assertEquals(listOf("alpha edited" to false, "bravo" to false), seen.last())

            assertEquals("bravo", composer.retractSteer(chatId, bravo.id))
            runCurrent()
            assertEquals(listOf("alpha edited" to false), seen.last())
            assertNull(composer.retractSteer(chatId, bravo.id))
            job.cancel()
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
