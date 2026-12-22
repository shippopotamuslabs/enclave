package com.browntowndev.enclave.application.usecase.chat

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Encodes buffered float samples as a mono PCM16 WAV at the capture
 * rate (ENC-1157): `AndroidAudioCapture` records at 16 kHz mono, the
 * same rate local Whisper consumes. Pure and allocation-only; the
 * encoded bytes are the caller's buffered utterance, never logged.
 */
object WavEncoder {
    const val SAMPLE_RATE_HZ = 16_000

    fun encode(samples: FloatArray): ByteArray {
        val pcmBytes = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in samples) {
            val clamped = sample.coerceIn(-1f, 1f)
            pcmBytes.putShort((clamped * Short.MAX_VALUE).toInt().toShort())
        }
        val header = ByteBuffer.allocate(WAV_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(RIFF_OVERHEAD_BYTES + pcmBytes.capacity())
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM fmt chunk size
        header.putShort(1) // PCM format
        header.putShort(1) // mono
        header.putInt(SAMPLE_RATE_HZ)
        header.putInt(SAMPLE_RATE_HZ * 2) // byte rate
        header.putShort(2) // block align
        header.putShort(16) // bits per sample
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcmBytes.capacity())
        val wav = ByteArray(WAV_HEADER_BYTES + pcmBytes.capacity())
        header.rewind()
        header.get(wav, 0, WAV_HEADER_BYTES)
        pcmBytes.rewind()
        pcmBytes.get(wav, WAV_HEADER_BYTES, pcmBytes.capacity())
        return wav
    }

    private const val WAV_HEADER_BYTES = 44
    private const val RIFF_OVERHEAD_BYTES = 36
}
