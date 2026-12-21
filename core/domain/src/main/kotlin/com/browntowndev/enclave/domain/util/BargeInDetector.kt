package com.browntowndev.enclave.domain.util

/**
 * Stateful local barge-in detector extracted from `LiveVoiceCoordinator`
 * (ENC-788): baseline RMS EMA while assistant output plays, plus the count of
 * consecutive high-energy frames. Stateless level math lives in [PcmRms].
 */
class BargeInDetector {
    internal var baselineRms: Float = 0f

    private var highEnergyFrameCount: Int = 0

    /** EMA of capture levels while assistant output plays: retains 95%, adopts 5% per frame. */
    fun updateBaseline(micLevel: Float): Float {
        baselineRms = baselineRms * BASELINE_EMA_RETAIN + micLevel * BASELINE_EMA_ADOPT
        return baselineRms
    }

    internal fun bargeInThreshold(useFullDuplexCapture: Boolean): Float {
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
        val threshold = bargeInThreshold(useFullDuplexCapture)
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

    private companion object {
        const val BARGE_IN_RMS_THRESHOLD = 0.015f
        const val MIN_BARGE_IN_RMS_THRESHOLD = 0.012f
        const val BARGE_IN_BASELINE_MARGIN = 0.01f
        const val BARGE_IN_CONSECUTIVE_FRAMES = 3
        const val BASELINE_EMA_RETAIN = 0.95f
        const val BASELINE_EMA_ADOPT = 0.05f
    }
}
