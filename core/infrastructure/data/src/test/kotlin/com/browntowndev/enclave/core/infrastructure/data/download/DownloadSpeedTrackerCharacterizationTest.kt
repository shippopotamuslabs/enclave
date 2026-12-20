package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.core.testing.TestClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Characterization tests (ENC-791) pinning the ETA formatting behavior that
 * [DownloadSpeedTracker.formatEta] and WorkProgressParser's private formatter
 * already agree on, written before the two copies were consolidated onto
 * `com.browntowndev.enclave.domain.util.formatEta`.
 */
@Tag("characterization")
class DownloadSpeedTrackerCharacterizationTest {
    private val tracker = DownloadSpeedTracker(TestClock())

    @Test
    fun `negative seconds report calculating`() {
        assertEquals("Calculating...", tracker.formatEta(-1L))
        assertEquals("Calculating...", tracker.formatEta(-3600L))
    }

    @Test
    fun `under a minute reports less than one minute`() {
        assertEquals("< 1 min", tracker.formatEta(0L))
        assertEquals("< 1 min", tracker.formatEta(30L))
        assertEquals("< 1 min", tracker.formatEta(59L))
    }

    @Test
    fun `minutes are whole minutes with no seconds component`() {
        assertEquals("1 min", tracker.formatEta(60L))
        assertEquals("1 min", tracker.formatEta(119L))
        assertEquals("59 min", tracker.formatEta(3599L))
    }

    @Test
    fun `exactly one hour reports one decimal hour`() {
        assertEquals("1.0 hours", tracker.formatEta(3600L))
    }
}
