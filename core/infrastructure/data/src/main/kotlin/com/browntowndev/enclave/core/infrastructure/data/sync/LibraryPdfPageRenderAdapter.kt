package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import com.browntowndev.enclave.application.port.repository.LibraryPdfRenderPort
import com.browntowndev.enclave.application.port.repository.PdfPageRender
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Viewer page render size cap in pixels; pages never upscale past their own size. */
private const val PDF_VIEWER_MAX_DIMENSION_PX: Int = 1024

/**
 * [LibraryPdfRenderPort] adapter (ENC-1088, bytes-in since ENC-1314): rasterizes
 * one PDF page to PNG on IO from caller-resolved decrypted bytes.
 * Corrupt or unreadable content yields null; the viewer turns that
 * into its error state.
 */
@Singleton
class LibraryPdfPageRenderAdapter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : LibraryPdfRenderPort {
        override suspend fun renderPage(
            pdfBytes: ByteArray,
            pageIndex: Int,
        ): PdfPageRender? {
            val rendered =
                withContext(Dispatchers.IO) {
                    renderPdfPage(
                        cacheDir = context.cacheDir,
                        bytes = pdfBytes,
                        pageIndex = pageIndex,
                        maxDimensionPx = PDF_VIEWER_MAX_DIMENSION_PX,
                        allowUpscale = false,
                    )
                } ?: return null
            return PdfPageRender(pngBytes = rendered.pngBytes, pageCount = rendered.pageCount)
        }
    }
