package com.browntowndev.enclave.core.ui.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * Fixed-capacity ring buffer of recent waveform volumes, oldest first.
 *
 * One remembered instance owns the write index and sample count that the
 * waveform producers previously kept as separate snapshot states next to a
 * raw [FloatArray]. Appends never allocate: once the buffer is full, each
 * [append] overwrites the oldest sample. [size] is snapshot state, so reads
 * during composition or drawing invalidate when samples are appended or the
 * history is cleared.
 */
class WaveformHistory(
    val capacity: Int,
) {
    init {
        require(capacity > 0) { "WaveformHistory capacity must be positive, was $capacity" }
    }

    private val buffer = FloatArray(capacity)
    private var writeIndex by mutableIntStateOf(0)

    /** Number of samples currently stored, capped at [capacity]. */
    var size: Int by mutableIntStateOf(0)
        private set

    /** Records [value] as the newest sample, overwriting the oldest when full. */
    fun append(value: Float) {
        buffer[writeIndex] = value
        writeIndex = (writeIndex + 1) % capacity
        if (size < capacity) {
            size += 1
        }
    }

    /** Returns the sample at [index], where 0 is the oldest stored sample. */
    operator fun get(index: Int): Float {
        require(index in 0 until size) {
            "WaveformHistory index $index out of bounds for size $size"
        }
        val oldestIndex = (writeIndex - size + capacity) % capacity
        return buffer[(oldestIndex + index) % capacity]
    }

    /**
     * Index of the first sample visible in a window showing the newest
     * [displayCount] samples: `size - min(size, displayCount)`.
     */
    fun windowStart(displayCount: Int): Int = size - minOf(size, displayCount)

    /** Drops every stored sample; stale buffer contents are never read again. */
    fun clear() {
        writeIndex = 0
        size = 0
    }
}
