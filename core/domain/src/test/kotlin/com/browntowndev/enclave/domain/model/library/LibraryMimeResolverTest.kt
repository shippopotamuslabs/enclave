package com.browntowndev.enclave.domain.model.library

import com.browntowndev.enclave.domain.model.artifact.MimeType

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LibraryMimeResolverTest {
    @Test
    fun mimeTypeForMediaType_mapsKnownTypesCaseInsensitively() {
        assertEquals("video/mp4", LibraryMimeResolver.mimeTypeForMediaType("VIDEO"))
        assertEquals("video/mp4", LibraryMimeResolver.mimeTypeForMediaType("video"))
        assertEquals("audio/mpeg", LibraryMimeResolver.mimeTypeForMediaType("MUSIC"))
        assertEquals("audio/mpeg", LibraryMimeResolver.mimeTypeForMediaType("audio"))
        assertEquals("image/png", LibraryMimeResolver.mimeTypeForMediaType("IMAGE"))
        assertEquals("image/png", LibraryMimeResolver.mimeTypeForMediaType("unknown"))
    }

    @Test
    fun segmentForMimeType_classifiesMediaAndDocuments() {
        assertEquals(LibrarySegment.MEDIA, LibraryMimeResolver.segmentForMimeType("image/png"))
        assertEquals(LibrarySegment.MEDIA, LibraryMimeResolver.segmentForMimeType("IMAGE/WEBP"))
        assertEquals(LibrarySegment.MEDIA, LibraryMimeResolver.segmentForMimeType("video/mp4"))
        assertEquals(LibrarySegment.MEDIA, LibraryMimeResolver.segmentForMimeType("audio/mpeg"))
        assertEquals(LibrarySegment.DOCUMENTS, LibraryMimeResolver.segmentForMimeType("application/pdf"))
        assertEquals(LibrarySegment.DOCUMENTS, LibraryMimeResolver.segmentForMimeType("text/html"))
        assertEquals(LibrarySegment.DOCUMENTS, LibraryMimeResolver.segmentForMimeType("text/markdown"))
        assertEquals(LibrarySegment.DOCUMENTS, LibraryMimeResolver.segmentForMimeType(MimeType.WORD.value))
        assertEquals(LibrarySegment.DOCUMENTS, LibraryMimeResolver.segmentForMimeType(MimeType.EXCEL.value))
        assertEquals(LibrarySegment.DOCUMENTS, LibraryMimeResolver.segmentForMimeType(MimeType.POWERPOINT.value))
    }

    @Test
    fun documentFormatFor_classifiesHtmlPdfOfficeAndOther() {
        assertEquals(LibraryDocumentFormat.HTML, LibraryMimeResolver.documentFormatFor("text/html", isInteractiveHtml = false))
        assertEquals(LibraryDocumentFormat.HTML, LibraryMimeResolver.documentFormatFor("APPLICATION/XHTML+XML", isInteractiveHtml = false))
        assertEquals(LibraryDocumentFormat.HTML, LibraryMimeResolver.documentFormatFor("application/octet-stream", isInteractiveHtml = true))
        assertEquals(LibraryDocumentFormat.PDF, LibraryMimeResolver.documentFormatFor("application/pdf", isInteractiveHtml = false))
        assertEquals(LibraryDocumentFormat.OFFICE, LibraryMimeResolver.documentFormatFor(MimeType.WORD.value, isInteractiveHtml = false))
        assertEquals(LibraryDocumentFormat.OFFICE, LibraryMimeResolver.documentFormatFor(MimeType.EXCEL.value, isInteractiveHtml = false))
        assertEquals(
            LibraryDocumentFormat.OFFICE,
            LibraryMimeResolver.documentFormatFor(MimeType.POWERPOINT.value, isInteractiveHtml = false),
        )
        assertEquals(
            LibraryDocumentFormat.OFFICE,
            LibraryMimeResolver.documentFormatFor(
                "APPLICATION/VND.MS-WORD.DOCUMENT.MACROENABLED.12; charset=binary",
                isInteractiveHtml = false,
            ),
        )
        assertEquals(
            LibraryDocumentFormat.OFFICE,
            LibraryMimeResolver.documentFormatFor("application/vnd.ms-excel.sheet.macroenabled.12", isInteractiveHtml = false),
        )
        assertEquals(
            LibraryDocumentFormat.OFFICE,
            LibraryMimeResolver.documentFormatFor("application/vnd.ms-powerpoint.presentation.macroenabled.12", isInteractiveHtml = false),
        )
        assertEquals(LibraryDocumentFormat.OFFICE, LibraryMimeResolver.documentFormatFor("application/msword", isInteractiveHtml = false))
        assertEquals(
            LibraryDocumentFormat.OFFICE,
            LibraryMimeResolver.documentFormatFor("application/vnd.ms-excel", isInteractiveHtml = false),
        )
        assertEquals(
            LibraryDocumentFormat.OFFICE,
            LibraryMimeResolver.documentFormatFor("application/vnd.ms-powerpoint", isInteractiveHtml = false),
        )
        assertEquals(LibraryDocumentFormat.OTHER, LibraryMimeResolver.documentFormatFor("text/markdown", isInteractiveHtml = false))
        assertEquals(LibraryDocumentFormat.OTHER, LibraryMimeResolver.documentFormatFor("text/plain", isInteractiveHtml = false))
        assertEquals(
            LibraryDocumentFormat.OTHER,
            LibraryMimeResolver.documentFormatFor("application/octet-stream", isInteractiveHtml = false),
        )
    }
}
