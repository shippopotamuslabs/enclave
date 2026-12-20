package com.browntowndev.enclave.domain.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Enforcing spec tests for the ENC-791 slice 1 consolidation.
 *
 * These started as characterization tests pinning the reference behavior
 * (WorkProgressParser's formatted ETA). The assertions that exposed the
 * diverged bug — unformatted fractional hours in DownloadSpeedTracker —
 * now assert the fixed intended behavior, so the characterization tag is
 * removed and the names state the spec. JSON escaping is spec'd by the
 * infrastructure round-trip tests through the public APIs of
 * LocalToolResultPolicy and ConversationErrorMapper, not here.
 */
class FormatUtilsTest {
    @Test
    fun `formatEta formats fractional hours to one decimal place`() {
        assertEquals("1.0 hours", formatEta(3661L))
        assertEquals("1.5 hours", formatEta(5400L))
        assertEquals("2.3 hours", formatEta(8100L))
    }

    @Test
    fun `formatEta formats large hour values to one decimal place`() {
        assertEquals("10.0 hours", formatEta(36_000L))
        assertEquals("27.8 hours", formatEta(100_000L))
    }

    @Test
    fun `formatEta keeps the shared minute and sub-minute rendering`() {
        assertEquals("< 1 min", formatEta(0L))
        assertEquals("< 1 min", formatEta(59L))
        assertEquals("1 min", formatEta(60L))
        assertEquals("59 min", formatEta(3599L))
        assertEquals("1.0 hours", formatEta(3600L))
    }

    @Test
    fun `formatEta reports calculating for negative seconds`() {
        assertEquals("Calculating...", formatEta(-1L))
    }
}
