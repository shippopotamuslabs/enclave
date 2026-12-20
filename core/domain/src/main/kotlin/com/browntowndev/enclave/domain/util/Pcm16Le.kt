package com.browntowndev.enclave.domain.util

/** Shared signed 16-bit little-endian sample decode for domain audio DSP. */
internal object Pcm16Le {
    const val BYTE_MASK = 0xFF
    const val BYTES_PER_SAMPLE = 2
    const val PCM16_SAMPLE_MAX = 32_767
    const val PCM16_UNSIGNED_RANGE = 65_536
    const val PCM16_SIGNED_MIN = -32_768
    const val PCM16_SIGNED_MAX = 32_767

    fun signedSampleAt(
        frame: ByteArray,
        index: Int,
    ): Int {
        val low = frame[index].toInt() and BYTE_MASK
        val high = frame[index + 1].toInt() and BYTE_MASK
        val sample = (high shl 8) or low
        return if (sample > PCM16_SAMPLE_MAX) sample - PCM16_UNSIGNED_RANGE else sample
    }
}
