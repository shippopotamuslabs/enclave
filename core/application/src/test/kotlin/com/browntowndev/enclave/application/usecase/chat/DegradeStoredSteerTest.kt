package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.SteerHandoffPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeTurnSteerPort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.model.chat.SteerRowText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

// ENC-1223: degradeStoredSteer claims the row (PENDING -> DEGRADED) before it
// saves the plain user message. The claim excludes a replacement session
// adopting and consuming the same row mid-save. No path transitions DEGRADED
// back to PENDING (Chomp F2/F8): a failed save leaves the claim in place and
// a later presentation resumes it, and a resume whose plain message already
// exists hands off nothing. The production writer keys the plain message by
// steer id, so a resume cannot insert a second row.
class DegradeStoredSteerTest {
    private val chatId = ChatId("chat")
    private val steerId = SteerId("steer-1")

    @Test
    fun `a row already consumed by a replacement saves no plain message`() =
        runTest {
            val port = FakeTurnSteerPort()
            val messages = FakeMessagePort()
            val row = pendingRow()
            assertTrue(port.insertPending(row))
            assertTrue(port.transition(row.copy(phase = SteerPhase.CONSUMED, ordinal = 3), SteerPhase.PENDING))

            val handoff = degradeStoredSteer(port, MessagePortSteerHandoffWriter(messages, TestClock()), row)

            assertNull(handoff)
            assertTrue(messages.messages().isEmpty())
            assertEquals(SteerPhase.CONSUMED, port.load(steerId)?.phase)
        }

    // Second presentation returns null now (Chomp F1): reconcile presents
    // DEGRADED rows on every run, so a resume that already saved must be a
    // no-op instead of handing off the same steer again.
    @Test
    fun `a degraded row resumes the save once and a second resume hands off nothing`() =
        runTest {
            val port = FakeTurnSteerPort()
            val messages = FakeMessagePort()
            val writer = MessagePortSteerHandoffWriter(messages, TestClock())
            val row = pendingRow()
            assertTrue(port.insertPending(row))
            val degraded = row.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN)
            assertTrue(port.transition(degraded, SteerPhase.PENDING))

            val first = degradeStoredSteer(port, writer, degraded)
            val second = degradeStoredSteer(port, writer, degraded)

            assertNotNull(first)
            assertNull(second)
            assertEquals("still here", first?.plainUserText)
            assertEquals(1, messages.messages().size)
            assertEquals("still here", messages.messages().single().content.text)
            assertEquals(Role.USER, messages.messages().single().role)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)
        }

    // Phase after failure is DEGRADED now, not PENDING (Chomp F2/F8): rolling
    // back to PENDING could resurrect a row a concurrent resume already saved
    // a plain message for. The claim stays and the retry resumes it.
    @Test
    fun `a failed save leaves the row degraded and the retry resumes it once`() =
        runTest {
            val port = FakeTurnSteerPort()
            val handoffPort = RecordingHandoffPort()
            val row = pendingRow()
            assertTrue(port.insertPending(row))
            handoffPort.failNextSave = IllegalStateException("disk")

            assertThrows<IllegalStateException> { degradeStoredSteer(port, handoffPort, row) }
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)
            assertTrue(handoffPort.saved.isEmpty())

            val handoff = degradeStoredSteer(port, handoffPort, row)

            assertEquals("still here", handoff?.plainUserText)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)
            assertEquals(listOf(Triple(chatId, steerId, "still here")), handoffPort.saved)
        }

    // Chomp F2: the owner claimed the row and is mid-save when a resume
    // (reconcile presenting the DEGRADED row) saves the plain message. The
    // owner's save then fails. The row must never return to PENDING, or a
    // replacement could adopt it and consume the envelope on top of the
    // plain message.
    @Test
    fun `a failed owner save never resurrects a row a resume already saved`() =
        runTest {
            val port = FakeTurnSteerPort()
            val messages = FakeMessagePort()
            val row = pendingRow()
            assertTrue(port.insertPending(row))
            val entered = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            // Capture inside the async block: runTest surfaces a child exception
            // as uncaught before any await can claim it.
            val owner =
                async {
                    try {
                        degradeStoredSteer(port, GatedFailingHandoffPort(entered, gate), row)
                        null
                    } catch (error: IllegalStateException) {
                        error
                    }
                }
            entered.await()

            val resumed =
                degradeStoredSteer(
                    port,
                    MessagePortSteerHandoffWriter(messages, TestClock()),
                    row.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN),
                )
            assertNotNull(resumed)
            gate.complete(Unit)

            assertEquals("disk", owner.await()?.message)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)
            assertTrue(port.pending().isEmpty())
            assertEquals(1, messages.messages().size)
            assertEquals("still here", messages.messages().single().content.text)
        }

    private fun pendingRow(): SteerRow =
        SteerRow(
            id = steerId,
            assistantMessageId = MessageId("assistant"),
            chatId = chatId,
            phase = SteerPhase.PENDING,
            verbatim = "still here",
            ordinal = SteerRowText.UNPLACED_ORDINAL,
        )

    private class RecordingHandoffPort : SteerHandoffPort {
        val saved = mutableListOf<Triple<ChatId, SteerId, String>>()
        var failNextSave: Throwable? = null

        override suspend fun savePlainUserMessage(
            chatId: ChatId,
            steerId: SteerId,
            verbatim: String,
        ) {
            val failure = failNextSave
            if (failure != null) {
                failNextSave = null
                throw failure
            }
            saved += Triple(chatId, steerId, verbatim)
        }

        override suspend fun plainMessageExists(steerId: SteerId): Boolean = saved.any { it.second == steerId }
    }

    /** Writer for the claim owner in the F2 race test: gates, then fails the save. */
    private class GatedFailingHandoffPort(
        private val entered: CompletableDeferred<Unit>,
        private val gate: CompletableDeferred<Unit>,
    ) : SteerHandoffPort {
        override suspend fun savePlainUserMessage(
            chatId: ChatId,
            steerId: SteerId,
            verbatim: String,
        ) {
            entered.complete(Unit)
            gate.await()
            throw IllegalStateException("disk")
        }

        override suspend fun plainMessageExists(steerId: SteerId): Boolean = false
    }
}
