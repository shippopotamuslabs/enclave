package com.browntowndev.enclave.core.infrastructure.data.sync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files

/**
 * Square-size fidelity decisions for the ingest preview renderers (ENC-1280).
 * Live PdfRenderer and WebView paths cannot run under Robolectric shadows;
 * their pure sizing and degradation decisions are pinned here.
 */
class LibraryPreviewRenderersTest {
    @Test
    fun `fit scale upscales previews and never enlarges viewer pages`() {
        assertEquals(1024f / 792f, fitScale(612, 792, 1024, allowUpscale = true))
        assertEquals(1024f / 2000f, fitScale(2000, 1000, 1024, allowUpscale = true))
        assertEquals(1f, fitScale(612, 792, 1024, allowUpscale = false))
        assertEquals(1024f / 2000f, fitScale(2000, 1000, 1024, allowUpscale = false))
        assertEquals(1024f, fitScale(0, 0, 1024, allowUpscale = true))
    }

    @Test
    fun `square edge follows density bounded by min and cap`() {
        assertEquals(512, squarePreviewEdgePx(1f))
        assertEquals(720, squarePreviewEdgePx(2f))
        assertEquals(SQUARE_PREVIEW_MAX_DIMENSION_PX, squarePreviewEdgePx(4f))
    }

    @Test
    fun `pdf page preview degrades to null for unreadable bytes`() {
        val cacheDir: File = Files.createTempDirectory("pdf_preview_test").toFile()

        val png = pdfPagePreviewPng(cacheDir, byteArrayOf(1, 2, 3))

        assertEquals(null, png)
    }
}
