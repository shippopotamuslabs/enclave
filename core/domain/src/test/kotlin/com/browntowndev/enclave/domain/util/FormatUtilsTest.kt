package com.browntowndev.enclave.domain.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.Locale

/**
 * Enforcing spec tests for the ENC-791 slice 1 and slice 2 consolidations.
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

    // ENC-791 slice 2 spec tests. The byte-size assertions below started as
    // characterization pins of two diverged copies: LocalModelAssetListView
    // rendered binary GiB at 2 decimals for every size ("0.47 GB" for a
    // 500 MB model, "1.86 GB" for 2_000_000_000 bytes), and
    // DeviceEnvironmentRepository's storage log truncated to whole GiB via
    // Long division ("1 GB" for 2_040_109_465 bytes, "0 GB" below 1 GiB).
    // Both now use formatBytes, so these assert the unified intended output.

    @Test
    fun `formatBytes renders sub-GB sizes in KB and MB instead of fractional GB`() {
        assertEquals("0 B", formatBytes(0L))
        assertEquals("999 B", formatBytes(999L))
        assertEquals("1.0 KB", formatBytes(1_000L))
        assertEquals("500.0 MB", formatBytes(500_000_000L))
    }

    @Test
    fun `formatBytes renders GB sizes in decimal GB at two decimal places`() {
        assertEquals("2.00 GB", formatBytes(2_000_000_000L))
        assertEquals("2.04 GB", formatBytes(2_040_109_465L))
        assertEquals("3.76 GB", formatBytes(3_758_096_384L))
        assertEquals("16.11 GB", formatBytes(16_106_127_360L))
    }

    @Test
    fun `formatBytes uses dot decimal separator regardless of default locale`() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("1.0 KB", formatBytes(1_000L))
            assertEquals("500.0 MB", formatBytes(500_000_000L))
            assertEquals("2.00 GB", formatBytes(2_000_000_000L))
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test
    fun `formatBytesPair joins downloaded and total with a slash`() {
        assertEquals("5.2 MB / 10.5 MB", formatBytesPair(5_242_880L, 10_485_760L))
        assertEquals("0 B / 999 B", formatBytesPair(0L, 999L))
        assertEquals("2.00 GB / 16.11 GB", formatBytesPair(2_000_000_000L, 16_106_127_360L))
    }

    @Test
    fun `formatDownloadSpeed renders one decimal place in MB per second`() {
        assertEquals("0.0 MB/s", formatDownloadSpeed(0.0))
        assertEquals("0.0 MB/s", formatDownloadSpeed(0.04))
        assertEquals("1.5 MB/s", formatDownloadSpeed(1.5))
        assertEquals("12.3 MB/s", formatDownloadSpeed(12.34))
        assertEquals("123.5 MB/s", formatDownloadSpeed(123.456))
    }
}
