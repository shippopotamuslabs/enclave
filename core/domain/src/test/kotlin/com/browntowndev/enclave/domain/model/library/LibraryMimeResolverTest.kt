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
    fun mimeTypeForArtifactFormat_mapsAllFormatsAndDefaultsNullToPdf() {
        MimeType.entries.forEach { format ->
            assertEquals(format.value, LibraryMimeResolver.mimeTypeForArtifactFormat(format))
        }
        assertEquals(MimeType.PDF.value, LibraryMimeResolver.mimeTypeForArtifactFormat(null))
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
    fun extensionFor_mapsKnownMimeTypesAndMediaFallback() {
        assertEquals("pdf", LibraryMimeResolver.extensionFor("application/pdf"))
        assertEquals("html", LibraryMimeResolver.extensionFor("text/html"))
        assertEquals("html", LibraryMimeResolver.extensionFor("APPLICATION/XHTML+XML"))
        assertEquals("md", LibraryMimeResolver.extensionFor("text/markdown"))
        assertEquals("txt", LibraryMimeResolver.extensionFor("text/plain"))
        assertEquals("csv", LibraryMimeResolver.extensionFor("text/csv"))
        assertEquals("json", LibraryMimeResolver.extensionFor("application/json"))
        assertEquals("docx", LibraryMimeResolver.extensionFor(MimeType.WORD.value))
        assertEquals("xlsx", LibraryMimeResolver.extensionFor(MimeType.EXCEL.value))
        assertEquals("pptx", LibraryMimeResolver.extensionFor(MimeType.POWERPOINT.value))
        assertEquals("png", LibraryMimeResolver.extensionFor("image/png"))
        assertEquals("jpg", LibraryMimeResolver.extensionFor("image/jpeg"))
        assertEquals("webp", LibraryMimeResolver.extensionFor("image/webp"))
        assertEquals("gif", LibraryMimeResolver.extensionFor("image/gif"))
        assertEquals("mp4", LibraryMimeResolver.extensionFor("video/mp4"))
        assertEquals("webm", LibraryMimeResolver.extensionFor("video/webm"))
        assertEquals("mp3", LibraryMimeResolver.extensionFor("audio/mpeg"))
        assertEquals("wav", LibraryMimeResolver.extensionFor("audio/wav"))
        assertEquals("m4a", LibraryMimeResolver.extensionFor("audio/mp4"))
        assertEquals("mp4", LibraryMimeResolver.extensionFor("application/octet-stream", mediaType = "VIDEO"))
        assertEquals("mp3", LibraryMimeResolver.extensionFor("application/octet-stream", mediaType = "MUSIC"))
        assertEquals("mp3", LibraryMimeResolver.extensionFor("application/octet-stream", mediaType = "audio"))
        assertEquals("png", LibraryMimeResolver.extensionFor("application/octet-stream", mediaType = "image"))
        assertEquals("bin", LibraryMimeResolver.extensionFor("application/octet-stream"))
    }
}
