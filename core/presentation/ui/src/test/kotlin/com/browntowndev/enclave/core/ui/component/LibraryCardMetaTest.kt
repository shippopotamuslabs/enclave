package com.browntowndev.enclave.core.ui.component

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Card meta line joins and relative-time buckets (ENC-1277). */
class LibraryCardMetaTest {
    private val now: Long = 1_700_000_000_000L

    @Test
    fun `meta line joins badge size and edited time`() {
        assertEquals(
            "PDF \u00B7 212.0 KB \u00B7 Edited 2h ago",
            libraryMetaLine("PDF", 212_000L, now - 2 * 3_600_000L, now),
        )
        assertEquals("DOCX", libraryMetaLine("DOCX", 0L, 0L, now))
        assertEquals("DOCX \u00B7 1.0 KB", libraryMetaLine("DOCX", 1_000L, 0L, now))
    }

    @Test
    fun `relative buckets and boundaries`() {
        assertEquals("Edited just now", formatRelativeEdited(now - 10_000L, now))
        assertEquals("Edited just now", formatRelativeEdited(now - 59_999L, now))
        assertEquals("Edited 1m ago", formatRelativeEdited(now - 60_000L, now))
        assertEquals("Edited 5m ago", formatRelativeEdited(now - 5 * 60_000L, now))
        assertEquals("Edited 1h ago", formatRelativeEdited(now - 3_600_000L, now))
        assertEquals("Edited 23h ago", formatRelativeEdited(now - 23 * 3_600_000L, now))
        assertEquals("Edited 1d ago", formatRelativeEdited(now - 86_400_000L, now))
        assertEquals("Edited 6d ago", formatRelativeEdited(now - 6 * 86_400_000L, now))
        assertEquals("Edited just now", formatRelativeEdited(now + 60_000L, now))
    }

    @Test
    fun `absolute date branch after a week`() {
        val eightDaysAgo = now - 8 * 86_400_000L
        val rendered = formatRelativeEdited(eightDaysAgo, now)
        assertTrue(rendered.startsWith("Edited "))
        assertTrue(rendered.length >= 12)
    }
}
