package com.browntowndev.enclave.core.infrastructure.data.mapper.message

import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SteerRowCodecTest {
    @Test
    fun `row codec round-trips a verbatim that contains newlines and the marker`() {
        val verbatim = "line one\n${SteeringEnvelope.MARKER}\nline two"
        val encoded =
            SteerRowCodec.encode(
                phase = SteerPhase.PENDING,
                chatId = "chat-1",
                verbatim = verbatim,
            )

        assertEquals(Triple(SteerPhase.PENDING, "chat-1", verbatim), SteerRowCodec.decode(encoded))
    }

    @Test
    fun `row codec rejects a truncated payload`() {
        assertNull(SteerRowCodec.decode("PENDING\n4\nhi"))
    }
}
