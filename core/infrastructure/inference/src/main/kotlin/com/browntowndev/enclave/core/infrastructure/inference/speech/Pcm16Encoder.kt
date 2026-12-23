package com.browntowndev.enclave.core.infrastructure.inference.speech

import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Encodes captured float samples as signed 16-bit little-endian mono
 * PCM binary frames (ENC-1166), the relay's STT audio format
 * (`relay/src/protocol.ts`). Same clamp/scale math as the WAV path
 * the one-shot transcription used, minus the WAV header. Capture is
 * already 16 kHz mono (`AndroidAudioCapture`), so no resampling
 * happens here.
 */
internal object Pcm16Encoder {
    fun encode(samples: FloatArray): ByteString {
        val buffer = ByteBuffer.allocate(samples.size * BYTES_PER_SAMPLE).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in samples) {
            val clamped = sample.coerceIn(-1f, 1f)
            buffer.putShort((clamped * Short.MAX_VALUE).toInt().toShort())
        }
        return buffer.array().toByteString()
    }

    private const val BYTES_PER_SAMPLE = 2
}
