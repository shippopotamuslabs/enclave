package com.browntowndev.enclave.domain.model.library

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LibraryPreviewPolicyTest {
    @Test
    fun kindFor_mapsPrimaryMimeTypes() {
        assertEquals(LibraryPreviewKind.IMAGE_THUMBNAIL, LibraryPreviewPolicy.kindFor("image/png", false))
        assertEquals(LibraryPreviewKind.VIDEO_FRAME, LibraryPreviewPolicy.kindFor("video/mp4", false))
        assertEquals(LibraryPreviewKind.PDF_PAGE, LibraryPreviewPolicy.kindFor("application/pdf", false))
        assertEquals(LibraryPreviewKind.HTML_SNAPSHOT, LibraryPreviewPolicy.kindFor("text/html", false))
        assertEquals(LibraryPreviewKind.HTML_SNAPSHOT, LibraryPreviewPolicy.kindFor("application/xhtml+xml", false))
        assertEquals(LibraryPreviewKind.TEXT_EXCERPT, LibraryPreviewPolicy.kindFor("text/markdown", false))
        assertEquals(LibraryPreviewKind.TEXT_EXCERPT, LibraryPreviewPolicy.kindFor("text/plain", false))
        assertEquals(LibraryPreviewKind.TEXT_EXCERPT, LibraryPreviewPolicy.kindFor("text/csv", false))
        assertEquals(LibraryPreviewKind.TEXT_EXCERPT, LibraryPreviewPolicy.kindFor("application/json", false))
    }

    @Test
    fun kindFor_officeWithoutSidecarIsTile_andSidecarWinsOverPrimaryType() {
        val docx = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        val xlsx = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        assertEquals(LibraryPreviewKind.TYPE_TILE, LibraryPreviewPolicy.kindFor(docx, false))
        assertEquals(LibraryPreviewKind.TYPE_TILE, LibraryPreviewPolicy.kindFor(xlsx, false))
        assertEquals(LibraryPreviewKind.PDF_PAGE, LibraryPreviewPolicy.kindFor(docx, true))
        assertEquals(LibraryPreviewKind.PDF_PAGE, LibraryPreviewPolicy.kindFor("application/pdf", true))
        assertEquals(LibraryPreviewKind.TYPE_TILE, LibraryPreviewPolicy.kindFor("application/octet-stream", false))
        assertEquals(LibraryPreviewKind.PDF_PAGE, LibraryPreviewPolicy.kindFor("application/octet-stream", true))
    }

    @Test
    fun kindFor_isCaseInsensitive() {
        assertEquals(LibraryPreviewKind.PDF_PAGE, LibraryPreviewPolicy.kindFor("Application/PDF", false))
        assertEquals(LibraryPreviewKind.IMAGE_THUMBNAIL, LibraryPreviewPolicy.kindFor("IMAGE/PNG", false))
    }

    @Test
    fun badgeLabelFor_coversFixtureTypes() {
        assertEquals("PDF", LibraryPreviewPolicy.badgeLabelFor("application/pdf"))
        assertEquals("HTML", LibraryPreviewPolicy.badgeLabelFor("text/html"))
        assertEquals(
            "DOCX",
            LibraryPreviewPolicy.badgeLabelFor("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
        )
        assertEquals(
            "XLSX",
            LibraryPreviewPolicy.badgeLabelFor("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
        )
        assertEquals("MD", LibraryPreviewPolicy.badgeLabelFor("text/markdown"))
        assertEquals("TXT", LibraryPreviewPolicy.badgeLabelFor("text/plain"))
        assertEquals("IMG", LibraryPreviewPolicy.badgeLabelFor("image/png"))
        assertEquals("VID", LibraryPreviewPolicy.badgeLabelFor("video/mp4"))
        assertEquals("FILE", LibraryPreviewPolicy.badgeLabelFor("application/octet-stream"))
    }

    @Test
    fun kindFor_andBadge_areLocaleIndependent() {
        val previous = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr"))
            assertEquals(LibraryPreviewKind.IMAGE_THUMBNAIL, LibraryPreviewPolicy.kindFor("IMAGE/PNG", false))
            assertEquals("PDF", LibraryPreviewPolicy.badgeLabelFor("APPLICATION/PDF"))
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }

    @Test
    fun excerptFromText_neverSplitsSurrogatePair() {
        val text = "a".repeat(LibraryPreviewPolicy.MAX_EXCERPT_CHARS - 1) + "\uD83D\uDE00" + " tail"
        val excerpt = LibraryPreviewPolicy.excerptFromText(text)
        assertTrue(excerpt != null && excerpt.length <= LibraryPreviewPolicy.MAX_EXCERPT_CHARS)
        assertTrue(excerpt != null && !excerpt.last().isHighSurrogate())
    }

    @Test
    fun excerptFromText_collapsesWhitespaceAndStripsMarkdown() {
        val excerpt =
            LibraryPreviewPolicy.excerptFromText(
                "# Quarterly Plan\n\nSee [the budget](https://example.com) for   details.\n\nNext steps follow.",
            )
        assertEquals("Quarterly Plan See the budget for details. Next steps follow.", excerpt)
    }

    @Test
    fun excerptFromText_truncatesToMaxChars() {
        val excerpt = LibraryPreviewPolicy.excerptFromText("word ".repeat(200))
        assertTrue(excerpt != null && excerpt.length <= LibraryPreviewPolicy.MAX_EXCERPT_CHARS)
    }

    @Test
    fun excerptFromText_blankReturnsNull() {
        assertNull(LibraryPreviewPolicy.excerptFromText("  \n\n  "))
        assertNull(LibraryPreviewPolicy.excerptFromText(""))
    }
}
