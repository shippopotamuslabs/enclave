package com.browntowndev.enclave.core.infrastructure.inference.tts

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Shared Gemini PCM-to-WAV builder (ENC-792): wraps raw PCM 16-bit 24kHz
 * mono audio in a WAV/RIFF header so players can decode it. Previously
 * duplicated byte-for-byte in GoogleTtsService and GoogleMediaStreamService.
 */
internal object GeminiPcmWav {
    const val TTS_SAMPLE_RATE = 24_000
    const val WAV_HEADER_SIZE = 44
    const val WAV_FMT_CHUNK_SIZE = 36

    fun wrapPcmInWav(pcmData: ByteArray): ByteArray {
        val sampleRate = TTS_SAMPLE_RATE
        val channels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val header = ByteArray(WAV_HEADER_SIZE)
        val buffer =
            ByteBuffer
                .wrap(header)
                .order(ByteOrder.LITTLE_ENDIAN)

        // RIFF chunk descriptor
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(WAV_FMT_CHUNK_SIZE + pcmData.size) // chunk size
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))

        // fmt sub-chunk
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16) // Subchunk1Size
        buffer.putShort(1) // AudioFormat: PCM
        buffer.putShort(channels.toShort())
        buffer.putInt(sampleRate)
        buffer.putInt(byteRate)
        buffer.putShort(blockAlign.toShort())
        buffer.putShort(bitsPerSample.toShort())

        // data sub-chunk
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(pcmData.size)

        return header + pcmData
    }
}
