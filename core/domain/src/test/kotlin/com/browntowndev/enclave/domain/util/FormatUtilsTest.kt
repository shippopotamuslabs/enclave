package com.browntowndev.enclave.domain.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Enforcing spec tests for the ENC-791 slice 1 consolidation.
 *
 * These started as characterization tests pinning the reference behaviors
 * (WorkProgressParser's formatted ETA and the quote/backslash escaping the
 * incomplete escapeJson copies already had). The assertions that exposed
 * the diverged bugs — unformatted fractional hours in DownloadSpeedTracker
 * and unescaped newline/CR/tab/control characters in LocalToolResultPolicy
 * and ConversationErrorMapper — now assert the fixed intended behavior, so
 * the characterization tag is removed and the names state the spec.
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

    @Test
    fun `escapeJson escapes newline carriage return and tab`() {
        assertEquals("a\\nb", escapeJson("a\nb"))
        assertEquals("a\\rb", escapeJson("a\rb"))
        assertEquals("a\\tb", escapeJson("a\tb"))
        assertEquals("a\\r\\n\\tb", escapeJson("a\r\n\tb"))
    }

    @Test
    fun `escapeJson escapes backspace form feed and other control characters`() {
        assertEquals("a\\bb", escapeJson("a\bb"))
        assertEquals("a\\fb", escapeJson("a\u000Cb"))
        assertEquals("a\\u0001b", escapeJson("a\u0001b"))
        assertEquals("a\\u001fb", escapeJson("a\u001Fb"))
    }

    @Test
    fun `escapeJson escapes quotes and backslashes and leaves plain text unchanged`() {
        assertEquals("line\\\"break\\\\", escapeJson("line\"break\\"))
        assertEquals("web_search", escapeJson("web_search"))
        assertEquals("", escapeJson(""))
    }

    @Test
    fun `escapeJson output round trips through a JSON parser`() {
        val raw = "quote \" backslash \\ newline \n cr \r tab \t ctrl \u0001 end"
        val parsed =
            Json.parseToJsonElement("\"" + escapeJson(raw) + "\"") as JsonPrimitive

        assertEquals(raw, parsed.content)
    }
}
