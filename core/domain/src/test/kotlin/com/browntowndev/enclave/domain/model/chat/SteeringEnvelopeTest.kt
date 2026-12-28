package com.browntowndev.enclave.domain.model.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SteeringEnvelopeTest {
    @Test
    fun `envelope is the marker, a newline, and the verbatim text with no mode field`() {
        val verbatim = "ship the notes"
        val facing = SteeringEnvelope.modelFacing(verbatim)

        assertEquals("${SteeringEnvelope.MARKER}\n$verbatim", facing)
        assertEquals("[New user message received while you were working]", SteeringEnvelope.MARKER)
        assertEquals(1, facing.split(SteeringEnvelope.MARKER).size - 1)
    }

    @Test
    fun `row codec round-trips a verbatim that contains newlines and the marker`() {
        val verbatim = "line one\n${SteeringEnvelope.MARKER}\nline two"
        val encoded =
            SteerRowText.encode(
                phase = SteerPhase.PENDING,
                chatId = "chat-1",
                verbatim = verbatim,
            )

        assertEquals(Triple(SteerPhase.PENDING, "chat-1", verbatim), SteerRowText.decode(encoded))
    }

    @Test
    fun `row codec rejects a truncated payload`() {
        assertNull(SteerRowText.decode("PENDING\n4\nhi"))
    }
}
