package com.browntowndev.enclave.core.infrastructure.data.profile.parse

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Characterization pins for the shared [parseIso8601Ms] helper (ENC-921).
 *
 * The helper already landed as the single home for the three identical
 * private copies in XaiExportParser, GenericFallbackParser, and
 * AnthropicExportParser (ENC-791, 68537edbe; the copies were byte-identical,
 * so there was no per-caller divergence to unify). These pins record the
 * union behavior every caller relies on: `Instant.parse(...).toEpochMilli()`
 * wrapped in runCatching, so anything unparseable reads as null and the
 * caller's nullable `createdAtMs` simply stays unset — the record is kept.
 */
@Tag("characterization")
class ParseIso8601MsTest {
    @Test
    fun `Z-suffixed timestamp parses to epoch millis`() {
        assertEquals(1705314600000L, "2024-01-15T10:30:00Z".parseIso8601Ms())
    }

    @Test
    fun `fractional seconds are accepted and truncated to millis`() {
        assertEquals(1705314600000L, "2024-01-15T10:30:00.000000Z".parseIso8601Ms())
        assertEquals(1705314600123L, "2024-01-15T10:30:00.123456789Z".parseIso8601Ms())
    }

    @Test
    fun `explicit offsets are accepted and normalized to UTC`() {
        assertEquals(1705314600000L, "2024-01-15T10:30:00+00:00".parseIso8601Ms())
        assertEquals(1705314600000L, "2024-01-15T10:30:00.000000+00:00".parseIso8601Ms())
        assertEquals(1705312800000L, "2024-01-15T15:30:00+05:30".parseIso8601Ms())
    }

    @Test
    fun `epoch boundary values parse exactly, including pre-epoch`() {
        assertEquals(0L, "1970-01-01T00:00:00Z".parseIso8601Ms())
        assertEquals(-1L, "1969-12-31T23:59:59.999Z".parseIso8601Ms())
    }

    @Test
    fun `timestamp without offset reads as null`() {
        assertNull("2024-01-15T10:30:00".parseIso8601Ms())
        assertNull("2024-01-15T10:30Z".parseIso8601Ms())
    }

    @Test
    fun `date-only, blank, and garbage input read as null`() {
        assertNull("2024-01-15".parseIso8601Ms())
        assertNull("".parseIso8601Ms())
        assertNull("not-a-date".parseIso8601Ms())
    }

    @Test
    fun `whitespace is not trimmed`() {
        assertNull(" 2024-01-15T10:30:00Z".parseIso8601Ms())
        assertNull("2024-01-15T10:30:00Z ".parseIso8601Ms())
    }

    @Test
    fun `bare epoch-millis string reads as null`() {
        // Callers that accept epoch millis (xAI MongoDB $date) try
        // toLongOrNull() first; the helper itself is ISO-8601 only.
        assertNull("1705314600000".parseIso8601Ms())
    }

    @Test
    fun `malformed created_at through a parser yields null date but keeps the record`() {
        val json =
            """
            [
              {
                "uuid": "anth-iso-1",
                "name": "Bad date",
                "created_at": "not-a-timestamp",
                "chat_messages": [
                  {"uuid": "m1", "sender": "human", "text": "hello",
                   "created_at": "2024-01-15T10:30:00"}
                ]
              }
            ]
            """.trimIndent()

        val (records, _) = AnthropicExportParser().parse("conversations.json", json)

        assertEquals(1, records.size)
        assertNull(records[0].createdAtMs)
        assertEquals(1, records[0].messages.size)
        assertNull(records[0].messages[0].createdAtMs)
    }
}
