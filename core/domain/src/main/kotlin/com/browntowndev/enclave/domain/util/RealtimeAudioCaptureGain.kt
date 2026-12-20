package com.browntowndev.enclave.domain.util

object RealtimeAudioCaptureGain {
    const val DEFAULT_MIC_GAIN = 1.75f
    private const val UNITY_GAIN = 1f
    private const val MIN_FRAME_BYTES = 2

    fun amplifyPcm16Le(
        frame: ByteArray,
        gain: Float = DEFAULT_MIC_GAIN,
    ): ByteArray {
        if (gain == UNITY_GAIN || frame.size < MIN_FRAME_BYTES) return frame
        val amplified = frame.copyOf()
        var index = 0
        while (index < amplified.size - 1) {
            val signed = Pcm16Le.signedSampleAt(amplified, index)
            val scaled = (signed * gain).toInt().coerceIn(Pcm16Le.PCM16_SIGNED_MIN, Pcm16Le.PCM16_SIGNED_MAX)
            val unsigned = if (scaled < 0) scaled + Pcm16Le.PCM16_UNSIGNED_RANGE else scaled
            amplified[index] = (unsigned and Pcm16Le.BYTE_MASK).toByte()
            amplified[index + 1] = ((unsigned shr 8) and Pcm16Le.BYTE_MASK).toByte()
            index += Pcm16Le.BYTES_PER_SAMPLE
        }
        return amplified
    }
}
