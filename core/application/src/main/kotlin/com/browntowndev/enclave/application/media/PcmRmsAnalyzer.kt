package com.browntowndev.enclave.application.media

import kotlin.math.sqrt

/**
 * Pure PCM16-LE RMS / audio-level analysis extracted from `LiveVoiceCoordinator`
 * (ENC-788). No Android types: callers pass raw bytes and plain levels.
 *
 * Characterization-pinned in `PcmRmsAnalyzerTest` (`@Tag("characterization")`):
 * levels are `sqrt(mean(s^2)) / 32768` over signed 16-bit little-endian
 * samples, clamped to `[0, 1]`; a trailing odd byte is ignored.
 */
class PcmRmsAnalyzer {
    var baselineRms: Float = 0f
        private set

    private var highEnergyFrameCount: Int = 0

    fun level(frame: ByteArray): Float = levelRange(frame, 0, frame.size)

    fun levelRange(
        frame: ByteArray,
        startByte: Int,
        endByte: Int,
    ): Float {
        if (endByte - startByte < 2) return 0f
        var sum = 0.0
        var index = startByte
        while (index < endByte - 1) {
            val low = frame[index].toInt() and BYTE_MASK
            val high = frame[index + 1].toInt() and BYTE_MASK
            val sample = (high shl 8) or low
            val signed = if (sample > PCM16_SAMPLE_MAX) sample - PCM16_UNSIGNED_RANGE else sample
            sum += signed.toDouble() * signed.toDouble()
            index += BYTES_PER_SAMPLE
        }
        val sampleCount = (endByte - startByte) / BYTES_PER_SAMPLE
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
            if (endByte - offset >= BYTES_PER_SAMPLE) {
                levels.add(levelRange(frame, offset, endByte))
            }
            offset += LEVEL_WINDOW_BYTES
        }
        return levels
    }

    fun decayedLevel(currentLevel: Float): Float = currentLevel * ASSISTANT_AUDIO_LEVEL_DECAY

    /** EMA of capture levels while assistant output plays: retains 95%, adopts 5% per frame. */
    fun updateBaseline(micLevel: Float): Float {
        baselineRms = baselineRms * BASELINE_EMA_RETAIN + micLevel * BASELINE_EMA_ADOPT
        return baselineRms
    }

    fun bargeInThreshold(
        baselineRms: Float,
        useFullDuplexCapture: Boolean,
    ): Float {
        if (!useFullDuplexCapture) return BARGE_IN_RMS_THRESHOLD
        return maxOf(
            MIN_BARGE_IN_RMS_THRESHOLD,
            baselineRms + BARGE_IN_BASELINE_MARGIN,
        )
    }

    /** Counts consecutive frames at or above the threshold; fires on the [BARGE_IN_CONSECUTIVE_FRAMES]-th. */
    fun observeHighEnergy(
        micLevel: Float,
        useFullDuplexCapture: Boolean,
    ): Boolean {
        val threshold = bargeInThreshold(baselineRms, useFullDuplexCapture)
        if (micLevel >= threshold) {
            highEnergyFrameCount += 1
        } else {
            highEnergyFrameCount = 0
        }
        return highEnergyFrameCount >= BARGE_IN_CONSECUTIVE_FRAMES
    }

    fun resetHighEnergyCount() {
        highEnergyFrameCount = 0
    }

    fun resetBargeInState() {
        highEnergyFrameCount = 0
        baselineRms = 0f
    }

    companion object {
        const val LEVEL_WINDOW_BYTES = 960
        const val LEVEL_SAMPLE_QUEUE_MAX = 96
        const val ASSISTANT_AUDIO_LEVEL_DECAY = 0.82f
        const val BARGE_IN_RMS_THRESHOLD = 0.015f
        const val MIN_BARGE_IN_RMS_THRESHOLD = 0.012f
        const val BARGE_IN_BASELINE_MARGIN = 0.01f
        const val BARGE_IN_CONSECUTIVE_FRAMES = 3
        const val BASELINE_EMA_RETAIN = 0.95f
        const val BASELINE_EMA_ADOPT = 0.05f

        private const val PCM16_SAMPLE_MAX = 32_767
        private const val PCM16_UNSIGNED_RANGE = 65_536
        private const val PCM16_NORMALIZATION_SCALE = 32_768f
        private const val BYTE_MASK = 0xFF
        private const val BYTES_PER_SAMPLE = 2
    }
}
