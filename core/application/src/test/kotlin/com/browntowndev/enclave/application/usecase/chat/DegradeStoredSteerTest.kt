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
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

// ENC-1223: degradeStoredSteer claims the row (PENDING -> DEGRADED) before it
// saves the plain user message. The claim excludes a replacement session
// adopting and consuming the same row mid-save. A failed save rolls the claim
// back to PENDING, and a DEGRADED row (a crash after the claim) resumes by
// saving again; the production writer keys the plain message by steer id, so
// a resume cannot insert a second row.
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

    @Test
    fun `a degraded row resumes the save once and a second resume inserts nothing`() =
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
            assertEquals(first, second)
            assertEquals("still here", first?.plainUserText)
            assertEquals(1, messages.messages().size)
            assertEquals("still here", messages.messages().single().content.text)
            assertEquals(Role.USER, messages.messages().single().role)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)
        }

    @Test
    fun `a failed save rolls the claim back to pending and the retry degrades once`() =
        runTest {
            val port = FakeTurnSteerPort()
            val handoffPort = RecordingHandoffPort()
            val row = pendingRow()
            assertTrue(port.insertPending(row))
            handoffPort.failNextSave = IllegalStateException("disk")

            assertThrows<IllegalStateException> { degradeStoredSteer(port, handoffPort, row) }
            assertEquals(SteerPhase.PENDING, port.load(steerId)?.phase)
            assertTrue(handoffPort.saved.isEmpty())

            val handoff = degradeStoredSteer(port, handoffPort, row)

            assertEquals("still here", handoff?.plainUserText)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)
            assertEquals(listOf(Triple(chatId, steerId, "still here")), handoffPort.saved)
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
    }
}
