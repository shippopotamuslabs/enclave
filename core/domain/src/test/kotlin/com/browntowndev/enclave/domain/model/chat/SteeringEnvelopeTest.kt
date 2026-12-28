package com.browntowndev.enclave.domain.model.chat

import org.junit.jupiter.api.Assertions.assertEquals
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
}
