package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.model.download.ModelFileName
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Characterization tests for [DownloadSpeedTracker] (ENC-942): per-file and
 * aggregate calculations share one implementation after the dedupe, so both
 * paths are pinned to identical arithmetic and guard behavior.
 */
class DownloadSpeedTrackerTest {
    private class FakeClock : Clock {
        var nowMs: Long = 0L

        override fun currentTimeMillis(): Long = nowMs
    }

    private val clock = FakeClock()
    private val tracker = DownloadSpeedTracker(clock)

    private companion object {
        const val MIB = 1024L * 1024L
    }

    @Test
    fun `single sample yields zero speed and unknown eta`() {
        clock.nowMs = 0L
        assertEquals(0.0 to -1L, tracker.calculateSpeedAndEta(ModelFileName("a.gguf"), 0L, 2 * MIB))
        assertEquals(0.0 to -1L, tracker.calculateAggregateSpeedAndEta(0L, 2 * MIB))
    }

    @Test
    fun `per-file speed and eta from two samples one second apart`() {
        clock.nowMs = 0L
        tracker.calculateSpeedAndEta(ModelFileName("a.gguf"), 0L, 2 * MIB)
        clock.nowMs = 1_000L
        val (speedMBps, etaSeconds) = tracker.calculateSpeedAndEta(ModelFileName("a.gguf"), MIB, 2 * MIB)
        assertEquals(1.0, speedMBps, 1e-9)
        assertEquals(1L, etaSeconds)
    }

    @Test
    fun `aggregate speed and eta use the same arithmetic as per-file`() {
        clock.nowMs = 0L
        tracker.calculateAggregateSpeedAndEta(0L, 2 * MIB)
        clock.nowMs = 1_000L
        val (speedMBps, etaSeconds) = tracker.calculateAggregateSpeedAndEta(MIB, 2 * MIB)
        assertEquals(1.0, speedMBps, 1e-9)
        assertEquals(1L, etaSeconds)
    }

    @Test
    fun `zero time difference yields zero speed and unknown eta`() {
        clock.nowMs = 5_000L
        tracker.calculateSpeedAndEta(ModelFileName("a.gguf"), 0L, 2 * MIB)
        val result = tracker.calculateSpeedAndEta(ModelFileName("a.gguf"), MIB, 2 * MIB)
        assertEquals(0.0 to -1L, result)
    }

    @Test
    fun `non-increasing bytes yields zero speed and unknown eta`() {
        clock.nowMs = 0L
        tracker.calculateSpeedAndEta(ModelFileName("a.gguf"), 2 * MIB, 4 * MIB)
        clock.nowMs = 1_000L
        val result = tracker.calculateSpeedAndEta(ModelFileName("a.gguf"), MIB, 4 * MIB)
        assertEquals(0.0 to -1L, result)
    }

    @Test
    fun `completed download reports speed with zero eta`() {
        clock.nowMs = 0L
        tracker.calculateSpeedAndEta(ModelFileName("a.gguf"), 0L, 2 * MIB)
        clock.nowMs = 1_000L
        val (speedMBps, etaSeconds) = tracker.calculateSpeedAndEta(ModelFileName("a.gguf"), 2 * MIB, 2 * MIB)
        assertEquals(2.0, speedMBps, 1e-9)
        assertEquals(0L, etaSeconds)
    }

    @Test
    fun `samples older than the ten second window are excluded`() {
        clock.nowMs = 0L
        tracker.calculateSpeedAndEta(ModelFileName("a.gguf"), 0L, 2 * MIB)
        clock.nowMs = 20_000L
        val result = tracker.calculateSpeedAndEta(ModelFileName("a.gguf"), MIB, 2 * MIB)
        assertEquals(0.0 to -1L, result)
    }

    @Test
    fun `per-file and aggregate sample streams are independent`() {
        clock.nowMs = 0L
        tracker.calculateAggregateSpeedAndEta(0L, 2 * MIB)
        clock.nowMs = 1_000L
        tracker.calculateAggregateSpeedAndEta(MIB, 2 * MIB)

        // Aggregate history must not leak into the per-file calculation.
        val result = tracker.calculateSpeedAndEta(ModelFileName("a.gguf"), MIB, 2 * MIB)
        assertEquals(0.0 to -1L, result)
    }

    @Test
    fun `clear resets one file and clearAll resets everything`() {
        clock.nowMs = 0L
        tracker.calculateSpeedAndEta(ModelFileName("a.gguf"), 0L, 2 * MIB)
        tracker.calculateAggregateSpeedAndEta(0L, 2 * MIB)

        tracker.clear(ModelFileName("a.gguf"))
        clock.nowMs = 1_000L
        assertEquals(0.0 to -1L, tracker.calculateSpeedAndEta(ModelFileName("a.gguf"), MIB, 2 * MIB))

        tracker.clearAll()
        assertEquals(0.0 to -1L, tracker.calculateAggregateSpeedAndEta(MIB, 2 * MIB))
    }
}
