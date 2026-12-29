package com.browntowndev.enclave.core.infrastructure.data.sync

import com.browntowndev.enclave.domain.model.artifact.MimeType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LibraryFileExtensionResolverTest {
    @Test
    fun extensionFor_mapsKnownMimeTypesAndMediaFallback() {
        assertEquals("pdf", LibraryFileExtensionResolver.extensionFor("application/pdf"))
        assertEquals("html", LibraryFileExtensionResolver.extensionFor("text/html"))
        assertEquals("html", LibraryFileExtensionResolver.extensionFor("APPLICATION/XHTML+XML"))
        assertEquals("md", LibraryFileExtensionResolver.extensionFor("text/markdown"))
        assertEquals("txt", LibraryFileExtensionResolver.extensionFor("text/plain"))
        assertEquals("csv", LibraryFileExtensionResolver.extensionFor("text/csv"))
        assertEquals("json", LibraryFileExtensionResolver.extensionFor("application/json"))
        assertEquals("docx", LibraryFileExtensionResolver.extensionFor(MimeType.WORD.value))
        assertEquals("xlsx", LibraryFileExtensionResolver.extensionFor(MimeType.EXCEL.value))
        assertEquals("pptx", LibraryFileExtensionResolver.extensionFor(MimeType.POWERPOINT.value))
        assertEquals("png", LibraryFileExtensionResolver.extensionFor("image/png"))
        assertEquals("jpg", LibraryFileExtensionResolver.extensionFor("image/jpeg"))
        assertEquals("webp", LibraryFileExtensionResolver.extensionFor("image/webp"))
        assertEquals("gif", LibraryFileExtensionResolver.extensionFor("image/gif"))
        assertEquals("mp4", LibraryFileExtensionResolver.extensionFor("video/mp4"))
        assertEquals("webm", LibraryFileExtensionResolver.extensionFor("video/webm"))
        assertEquals("mp3", LibraryFileExtensionResolver.extensionFor("audio/mpeg"))
        assertEquals("wav", LibraryFileExtensionResolver.extensionFor("audio/wav"))
        assertEquals("m4a", LibraryFileExtensionResolver.extensionFor("audio/mp4"))
        assertEquals("mp4", LibraryFileExtensionResolver.extensionFor("application/octet-stream", mediaType = "VIDEO"))
        assertEquals("mp3", LibraryFileExtensionResolver.extensionFor("application/octet-stream", mediaType = "MUSIC"))
        assertEquals("mp3", LibraryFileExtensionResolver.extensionFor("application/octet-stream", mediaType = "audio"))
        assertEquals("png", LibraryFileExtensionResolver.extensionFor("application/octet-stream", mediaType = "image"))
        assertEquals("bin", LibraryFileExtensionResolver.extensionFor("application/octet-stream"))
    }
}
