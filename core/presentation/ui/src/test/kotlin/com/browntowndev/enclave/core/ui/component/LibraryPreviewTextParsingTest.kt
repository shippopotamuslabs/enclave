package com.browntowndev.enclave.core.ui.component

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Mini-page parsing for text-family previews (ENC-1281). */
class LibraryPreviewTextParsingTest {
    @Test
    fun `markdown title line followed by blank becomes the heading`() {
        val page = parseMiniPage("# Quarterly Plan\n\nSee the budget for details.\nNext steps follow.", markdown = true)

        assertEquals("Quarterly Plan", page.heading)
        assertEquals(listOf("See the budget for details.", "Next steps follow."), page.bodyLines)
    }

    @Test
    fun `long first line stays body without a heading`() {
        val first = "This opening sentence runs well past the heading length limit for sure."
        val page = parseMiniPage("$first\nSecond line here.", markdown = false)

        assertNull(page.heading)
        assertEquals(listOf(first, "Second line here."), page.bodyLines)
    }

    @Test
    fun `single short line stays body without a heading`() {
        val page = parseMiniPage("Release Notes", markdown = false)

        assertNull(page.heading)
        assertEquals(listOf("Release Notes"), page.bodyLines)
    }

    @Test
    fun `markdown heading without body stays body`() {
        val page = parseMiniPage("# Release Notes", markdown = true)

        assertNull(page.heading)
        assertEquals(listOf("# Release Notes"), page.bodyLines)
    }

    @Test
    fun `csv rows cap at five rows and four columns with ellipsis`() {
        val text =
            (1..7).joinToString("\n") { row -> "a$row,b$row,c$row,d$row,e$row" }

        val rows = parseCsvRows(text)

        assertEquals(MAX_CSV_ROWS, rows.size)
        assertEquals(listOf("a1", "b1", "c1", "d1…"), rows.first())
    }

    @Test
    fun `csv short rows pad to the widest row`() {
        val rows = parseCsvRows("name,total,date\napples,12")

        assertEquals(listOf(listOf("name", "total", "date"), listOf("apples", "12", "")), rows)
    }

    @Test
    fun `code lines preserve indentation and cap count`() {
        val text = "{\n  \"a\": 1,\n    \"b\": [\n" + (1..12).joinToString("\n") { "  $it" }

        val lines = codeLines(text)

        assertEquals(MAX_CODE_LINES, lines.size)
        assertEquals("    \"b\": [", lines[2])
    }
}
