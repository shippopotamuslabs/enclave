package com.browntowndev.enclave.domain.model.library

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LibraryPreviewPolicyTest {
    private fun item(
        mimeType: String,
        sourceKind: LibrarySourceKind = LibrarySourceKind.CAC,
        documentJson: String? = null,
    ): LibraryItem =
        LibraryItem(
            id = "item-1",
            title = "Item",
            mimeType = mimeType,
            segment = LibrarySegment.DOCUMENTS,
            createdAt = 1_000L,
            modifiedAt = 1_000L,
            provenance = LibraryProvenance(sourceKind = sourceKind),
            documentJson = documentJson,
        )

    @Test
    fun kindForMimeType_mapsPrimaryMimeTypes() {
        assertEquals(LibraryPreviewKind.IMAGE_THUMBNAIL, LibraryPreviewPolicy.kindForMimeType("image/png"))
        assertEquals(LibraryPreviewKind.VIDEO_FRAME, LibraryPreviewPolicy.kindForMimeType("video/mp4"))
        assertEquals(LibraryPreviewKind.PDF_PAGE, LibraryPreviewPolicy.kindForMimeType("application/pdf"))
        assertEquals(LibraryPreviewKind.HTML_SNAPSHOT, LibraryPreviewPolicy.kindForMimeType("text/html"))
        assertEquals(LibraryPreviewKind.HTML_SNAPSHOT, LibraryPreviewPolicy.kindForMimeType("application/xhtml+xml"))
        assertEquals(LibraryPreviewKind.TEXT_EXCERPT, LibraryPreviewPolicy.kindForMimeType("text/markdown"))
        assertEquals(LibraryPreviewKind.TEXT_EXCERPT, LibraryPreviewPolicy.kindForMimeType("text/plain"))
        assertEquals(LibraryPreviewKind.TEXT_EXCERPT, LibraryPreviewPolicy.kindForMimeType("text/csv"))
        assertEquals(LibraryPreviewKind.TEXT_EXCERPT, LibraryPreviewPolicy.kindForMimeType("application/json"))
    }

    @Test
    fun kindFor_officeWithoutSidecarIsTile_andSidecarWinsOverPrimaryType() {
        val docx = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        val xlsx = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        val pptx = "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        assertEquals(LibraryPreviewKind.TYPE_TILE, LibraryPreviewPolicy.kindFor(item(docx), hasSidecarPreview = false))
        // Docgen Office twin (ENC-1278): docgen provenance + documentJson routes to PDF_PAGE.
        assertEquals(
            LibraryPreviewKind.PDF_PAGE,
            LibraryPreviewPolicy.kindFor(item(docx, LibrarySourceKind.DOCGEN, "{}"), hasSidecarPreview = false),
        )
        assertEquals(
            LibraryPreviewKind.PDF_PAGE,
            LibraryPreviewPolicy.kindFor(item(xlsx, LibrarySourceKind.DOCGEN, "{}"), hasSidecarPreview = false),
        )
        assertEquals(
            LibraryPreviewKind.PDF_PAGE,
            LibraryPreviewPolicy.kindFor(item(pptx, LibrarySourceKind.DOCGEN, "{}"), hasSidecarPreview = false),
        )
        assertEquals(
            LibraryPreviewKind.PDF_PAGE,
            LibraryPreviewPolicy.kindFor(item("application/vnd.ms-powerpoint", LibrarySourceKind.DOCGEN, "{}"), hasSidecarPreview = false),
        )
        assertEquals(
            LibraryPreviewKind.PDF_PAGE,
            LibraryPreviewPolicy.kindFor(item("application/vnd.ms-excel", LibrarySourceKind.DOCGEN, "{}"), hasSidecarPreview = false),
        )
        assertEquals(
            LibraryPreviewKind.PDF_PAGE,
            LibraryPreviewPolicy.kindFor(item("application/msword", LibrarySourceKind.DOCGEN, "{}"), hasSidecarPreview = false),
        )
        assertEquals(
            LibraryPreviewKind.PDF_PAGE,
            LibraryPreviewPolicy.kindFor(item(docx.uppercase(), LibrarySourceKind.DOCGEN, "{}"), hasSidecarPreview = false),
        )
        // Foreign Office items keep the tile even with documentJson present.
        assertEquals(
            LibraryPreviewKind.TYPE_TILE,
            LibraryPreviewPolicy.kindFor(item(docx, LibrarySourceKind.CAC, "{}"), hasSidecarPreview = false),
        )
        assertEquals(
            LibraryPreviewKind.TYPE_TILE,
            LibraryPreviewPolicy.kindFor(item(docx, LibrarySourceKind.DOCGEN), hasSidecarPreview = false),
        )
        assertEquals(LibraryPreviewKind.PDF_PAGE, LibraryPreviewPolicy.kindFor(item(docx), hasSidecarPreview = true))
        assertEquals(
            LibraryPreviewKind.PDF_PAGE,
            LibraryPreviewPolicy.kindFor(item("application/pdf"), hasSidecarPreview = true),
        )
        assertEquals(
            LibraryPreviewKind.TYPE_TILE,
            LibraryPreviewPolicy.kindFor(item("application/octet-stream"), hasSidecarPreview = false),
        )
        assertEquals(
            LibraryPreviewKind.PDF_PAGE,
            LibraryPreviewPolicy.kindFor(item("application/octet-stream"), hasSidecarPreview = true),
        )
    }

    @Test
    fun kindFor_isCaseInsensitive() {
        assertEquals(LibraryPreviewKind.PDF_PAGE, LibraryPreviewPolicy.kindForMimeType("Application/PDF"))
        assertEquals(LibraryPreviewKind.IMAGE_THUMBNAIL, LibraryPreviewPolicy.kindForMimeType("IMAGE/PNG"))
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
            assertEquals(LibraryPreviewKind.IMAGE_THUMBNAIL, LibraryPreviewPolicy.kindForMimeType("IMAGE/PNG"))
            assertEquals("PDF", LibraryPreviewPolicy.badgeLabelFor("APPLICATION/PDF"))
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }

    @Test
    fun previewLinesFromText_neverSplitsSurrogatePair() {
        val text = "a".repeat(LibraryPreviewPolicy.MAX_PREVIEW_LINES_CHARS - 1) + "\uD83D\uDE00" + " tail"
        val lines = LibraryPreviewPolicy.previewLinesFromText(text, markdown = false)
        assertTrue(lines != null && lines.length <= LibraryPreviewPolicy.MAX_PREVIEW_LINES_CHARS)
        assertTrue(lines != null && !lines.last().isHighSurrogate())
    }

    @Test
    fun previewLinesFromText_keepsFirstLinesAndStripsMarkdown() {
        val lines =
            LibraryPreviewPolicy.previewLinesFromText(
                "# Quarterly Plan\n\nSee [the budget](https://example.com) for   details.\nNext steps follow.",
                markdown = true,
            )
        assertEquals("# Quarterly Plan\n\nSee the budget for   details.\nNext steps follow.", lines)
    }

    @Test
    fun previewLinesFromText_capsLinesAndChars() {
        val many = (1..20).joinToString("\n") { "line $it" }
        val lines = LibraryPreviewPolicy.previewLinesFromText(many, markdown = false)
        assertEquals(LibraryPreviewPolicy.MAX_PREVIEW_LINES, lines?.lineSequence()?.count())
        val long = LibraryPreviewPolicy.previewLinesFromText("word ".repeat(400), markdown = false)
        assertTrue(long != null && long.length <= LibraryPreviewPolicy.MAX_PREVIEW_LINES_CHARS)
    }

    @Test
    fun previewLinesFromText_preservesIndentation() {
        val lines = LibraryPreviewPolicy.previewLinesFromText("{\n  \"a\": 1\n}", markdown = false)
        assertEquals("{\n  \"a\": 1\n}", lines)
    }

    @Test
    fun textFamilyForMimeType_mapsTextFamilies() {
        assertEquals(
            com.browntowndev.enclave.domain.model.library.LibraryTextFamily.MARKDOWN,
            LibraryPreviewPolicy.textFamilyForMimeType("text/markdown"),
        )
        assertEquals(
            com.browntowndev.enclave.domain.model.library.LibraryTextFamily.CSV,
            LibraryPreviewPolicy.textFamilyForMimeType("text/csv"),
        )
        assertEquals(
            com.browntowndev.enclave.domain.model.library.LibraryTextFamily.JSON,
            LibraryPreviewPolicy.textFamilyForMimeType("application/json"),
        )
        assertEquals(
            com.browntowndev.enclave.domain.model.library.LibraryTextFamily.OTHER,
            LibraryPreviewPolicy.textFamilyForMimeType("application/pdf"),
        )
    }

    @Test
    fun previewLinesFromText_collapsesBlankRunsAndDropsBlanksForNonMarkdown() {
        val markdown = LibraryPreviewPolicy.previewLinesFromText("Title\n\n\n\nBody", markdown = true)
        assertEquals("Title\n\nBody", markdown)
        val plain = LibraryPreviewPolicy.previewLinesFromText("a\n\nb", markdown = false)
        assertEquals("a\nb", plain)
    }

    @Test
    fun excerptNeedsRegeneration_onlyForLongSingleLineLegacy() {
        assertTrue(LibraryPreviewPolicy.excerptNeedsRegeneration("word ".repeat(40)))
        assertTrue(!LibraryPreviewPolicy.excerptNeedsRegeneration("short legacy line"))
        assertTrue(!LibraryPreviewPolicy.excerptNeedsRegeneration("multi\nline\nformat"))
        assertTrue(!LibraryPreviewPolicy.excerptNeedsRegeneration(null))
    }

    @Test
    fun previewLinesFromText_blankReturnsNull() {
        assertNull(LibraryPreviewPolicy.previewLinesFromText("  \n\n  ", markdown = false))
        assertNull(LibraryPreviewPolicy.previewLinesFromText("", markdown = true))
    }
}
