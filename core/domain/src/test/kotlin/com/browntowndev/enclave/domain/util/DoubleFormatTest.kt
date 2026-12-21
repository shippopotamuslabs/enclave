package com.browntowndev.enclave.domain.util

import com.browntowndev.enclave.core.testing.PinUsLocaleExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.util.Locale

/**
 * Characterization tests for the ENC-921 Double-formatting consolidation.
 *
 * These pin the pre-consolidation `String.format` ("%.*f") behavior of every
 * migrated copy exactly, including the divergences that the shared helper
 * preserves via its explicit `locale` parameter:
 *
 * - Default-locale copies (settings `Double.format`, OpenRouter metrics,
 *   BYOK tuning values, live-voice mic level) rendered in the default locale
 *   at call time (comma decimal separator under e.g. German).
 * - Locale.US copies ([formatBytes], [formatDownloadSpeed], [formatEta],
 *   chat telemetry speed/percent) always rendered with a dot separator.
 * - `Formatter` `%f` rounding is HALF_UP and never groups thousands; this
 *   differs from the DecimalFormat pricing copy, which stays in
 *   presentation (grouping, HALF_EVEN, 0-4 variable fraction digits).
 */
@ExtendWith(PinUsLocaleExtension::class)
@Tag("characterization")
class DoubleFormatTest {
    @Test
    fun `formatFixed US renders exactly the requested fraction digits`() {
        assertEquals("1.50", 1.5.formatFixed(2, Locale.US))
        assertEquals("12.3", 12.34.formatFixed(1, Locale.US))
        assertEquals("2", 2.4.formatFixed(0, Locale.US))
        assertEquals("13", 12.6.formatFixed(0, Locale.US))
        assertEquals("0.00", 0.0.formatFixed(2, Locale.US))
    }

    @Test
    fun `formatFixed rounds HALF_UP like Formatter percent-f`() {
        // 2.5 at 0 digits is "3" under HALF_UP; DecimalFormat HALF_EVEN would give "2".
        assertEquals("3", 2.5.formatFixed(0, Locale.US))
        assertEquals("0.13", 0.125.formatFixed(2, Locale.US))
    }

    @Test
    fun `formatFixed never groups thousands`() {
        assertEquals("1234567.89", 1234567.891.formatFixed(2, Locale.US))
        assertEquals("1000.0", 1000.0.formatFixed(1, Locale.US))
    }

    @Test
    fun `formatFixed defaults to the default locale read at call time`() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("1,50", 1.5.formatFixed(2))
            assertEquals("1.50", 1.5.formatFixed(2, Locale.US))
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test
    fun `formatFixed renders NaN and infinities exactly like Formatter`() {
        // Pin pass-through to Formatter's own rendering (its infinity symbol
        // is locale data, not something to hard-code here).
        assertEquals(String.format(Locale.US, "%.2f", Double.NaN), Double.NaN.formatFixed(2, Locale.US))
        assertEquals(
            String.format(Locale.US, "%.2f", Double.POSITIVE_INFINITY),
            Double.POSITIVE_INFINITY.formatFixed(2, Locale.US),
        )
        assertEquals(
            String.format(Locale.US, "%.1f", Double.NEGATIVE_INFINITY),
            Double.NEGATIVE_INFINITY.formatFixed(1, Locale.US),
        )
    }

    @Test
    fun `formatFixed preserves negative zero sign`() {
        assertEquals("-0.0", (-0.0).formatFixed(1, Locale.US))
    }

    @Test
    fun `formatFixed Float overload matches the widened Double rendering`() {
        assertEquals("1.50", 1.5f.formatFixed(2, Locale.US))
        assertEquals("0.13", 0.125f.formatFixed(2, Locale.US))
        assertEquals("3", 2.5f.formatFixed(0, Locale.US))
        assertEquals("NaN", Float.NaN.formatFixed(3, Locale.US))
    }
}
