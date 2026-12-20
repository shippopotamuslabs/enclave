package com.browntowndev.enclave.domain.util

import kotlin.math.sqrt

/**
 * Stateless PCM16-LE RMS / audio-level math extracted from `LiveVoiceCoordinator`
 * (ENC-788). Levels are `sqrt(mean(s^2)) / 32768` over signed 16-bit
 * little-endian samples, clamped to `[0, 1]`; a trailing odd byte is ignored.
 * Stateful barge-in detection lives in [BargeInDetector].
 */
object PcmRms {
    const val LEVEL_SAMPLE_QUEUE_MAX = 96

    internal const val LEVEL_WINDOW_BYTES = 960

    private const val ASSISTANT_AUDIO_LEVEL_DECAY = 0.82f
    private const val PCM16_NORMALIZATION_SCALE = 32_768f

    fun level(frame: ByteArray): Float = levelRange(frame, 0, frame.size)

    internal fun levelRange(
        frame: ByteArray,
        startByte: Int,
        endByte: Int,
    ): Float {
        if (endByte - startByte < Pcm16Le.BYTES_PER_SAMPLE) return 0f
        var sum = 0.0
        var index = startByte
        while (index < endByte - 1) {
            val signed = Pcm16Le.signedSampleAt(frame, index)
            sum += signed.toDouble() * signed.toDouble()
            index += Pcm16Le.BYTES_PER_SAMPLE
        }
        val sampleCount = (endByte - startByte) / Pcm16Le.BYTES_PER_SAMPLE
        if (sampleCount == 0) return 0f
        val rms = sqrt(sum / sampleCount).toFloat() / PCM16_NORMALIZATION_SCALE
        return rms.coerceIn(0f, 1f)
    }

    /** Per-window levels of [frame], split at [LEVEL_WINDOW_BYTES]; a final partial window of at least one sample is kept. */
    fun windowLevels(frame: ByteArray): List<Float> {
        val levels = mutableListOf<Float>()
        var offset = 0
        while (offset < frame.size) {
            val endByte = minOf(offset + LEVEL_WINDOW_BYTES, frame.size)
            if (endByte - offset >= Pcm16Le.BYTES_PER_SAMPLE) {
                levels.add(levelRange(frame, offset, endByte))
            }
            offset += LEVEL_WINDOW_BYTES
        }
        return levels
    }

    fun decayedLevel(currentLevel: Float): Float = currentLevel * ASSISTANT_AUDIO_LEVEL_DECAY
}
