package com.browntowndev.enclave.core.infrastructure.inference.tts

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Characterization tests (ENC-792) pinning the exact WAV bytes both former
 * builder copies produced. The copies were byte-identical: the only textual
 * difference, `putShort(1)` versus `putShort(1.toShort())`, emits the same bytes.
 */
@Tag("characterization")
class GeminiPcmWavCharacterizationTest {
    @Test
    fun `header bytes are exact for a known PCM payload`() {
        val pcmData = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val wavBytes = GeminiPcmWav.wrapPcmInWav(pcmData)

        assertEquals(44 + pcmData.size, wavBytes.size)
        // Full header field-by-field, little-endian, at its exact offsets.
        val buffer = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(wavBytes.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals(36 + pcmData.size, buffer.getInt(4))
        assertEquals("WAVE", String(wavBytes.copyOfRange(8, 12), Charsets.US_ASCII))
        assertEquals("fmt ", String(wavBytes.copyOfRange(12, 16), Charsets.US_ASCII))
        assertEquals(16, buffer.getInt(16))
        assertEquals(1, buffer.getShort(20).toInt())
        assertEquals(1, buffer.getShort(22).toInt())
        assertEquals(24_000, buffer.getInt(24))
        assertEquals(48_000, buffer.getInt(28))
        assertEquals(2, buffer.getShort(32).toInt())
        assertEquals(16, buffer.getShort(34).toInt())
        assertEquals("data", String(wavBytes.copyOfRange(36, 40), Charsets.US_ASCII))
        assertEquals(pcmData.size, buffer.getInt(40))
        assertArrayEquals(pcmData, wavBytes.copyOfRange(44, wavBytes.size))
    }

    @Test
    fun `empty PCM payload still produces a 44 byte header with zero data size`() {
        val wavBytes = GeminiPcmWav.wrapPcmInWav(ByteArray(0))

        assertEquals(44, wavBytes.size)
        val buffer = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(36, buffer.getInt(4))
        assertEquals(0, buffer.getInt(40))
    }
}
