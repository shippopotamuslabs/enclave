package com.browntowndev.enclave.domain.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Pins ENC-1197 chomp fixes: bounded field values and tabular result rows. */
class ToolCallDetailParserTest {
    @Test
    fun `oversized argument field value is bounded with ellipsis`() {
        val big = "x".repeat(900)
        val detail =
            ToolCallDetailParser.parse(
                toolName = "write_file",
                argumentsJson = "{\"content\":\"$big\"}",
                resultJson = null,
                detailJson = null,
            )
        assertEquals(601, detail.fields.single().value.length)
        assertTrue(detail.fields.single().value.endsWith("…"))
    }

    @Test
    fun `tabular result array of objects becomes result rows`() {
        val detail =
            ToolCallDetailParser.parse(
                toolName = "run_command",
                argumentsJson = "{\"command\":\"ls\"}",
                resultJson = "[{\"name\":\"a.txt\",\"size\":12},{\"name\":\"b.txt\",\"size\":3}]",
                detailJson = null,
            )
        assertEquals(listOf("a.txt", "b.txt"), detail.rows.map { it.title })
        assertEquals("12", detail.rows[0].subtitle)
        assertEquals("name", detail.rows[0].titleLabel)
        assertEquals("size", detail.rows[0].valueLabel)
    }

    @Test
    fun `tabular rows inside result object field become result rows`() {
        val detail =
            ToolCallDetailParser.parse(
                toolName = "list_processes",
                argumentsJson = "{}",
                resultJson = "{\"processes\":[{\"pid\":42,\"name\":\"worker\"}]}",
                detailJson = null,
            )
        assertEquals(listOf("42"), detail.rows.map { it.title })
    }
}
