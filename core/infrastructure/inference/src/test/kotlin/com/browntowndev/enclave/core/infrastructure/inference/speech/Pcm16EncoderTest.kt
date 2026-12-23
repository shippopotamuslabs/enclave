package com.browntowndev.enclave.core.infrastructure.inference.speech

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** PCM16 LE encoding tests (ENC-1166), mirroring the WAV path's clamp/scale math. */
class Pcm16EncoderTest {
    @Test
    fun `encodes samples as signed 16-bit little-endian`() {
        val bytes = Pcm16Encoder.encode(floatArrayOf(0f, 1f, -1f, 0.5f, -0.5f)).toByteArray()

        // 0 -> 0x0000; 32767 -> 0x7FFF; -32767 -> 0x8001; 16383 -> 0x3FFF; -16383 -> 0xC001 (LE each).
        assertArrayEquals(
            byteArrayOf(0, 0, -1, 127, 1, -128, -1, 63, 1, -64),
            bytes,
        )
    }

    @Test
    fun `clamps out-of-range samples like the WAV encoder`() {
        val bytes = Pcm16Encoder.encode(floatArrayOf(2f, -2f)).toByteArray()

        assertArrayEquals(byteArrayOf(-1, 127, 1, -128), bytes)
    }

    @Test
    fun `empty input encodes to empty bytes`() {
        assertEquals(0, Pcm16Encoder.encode(FloatArray(0)).size)
    }
}
