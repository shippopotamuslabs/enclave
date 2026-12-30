package com.browntowndev.enclave.application.port.repository

/** One rendered PDF page for the paged document viewer (ENC-1088). */
class PdfPageRender(
    val pngBytes: ByteArray,
    val pageCount: Int,
)

/**
 * Renders PDF pages from already-resolved decrypted bytes for the fullscreen
 * viewer (ENC-1314). Byte resolution lives in
 * `RenderLibraryItemPdfPageUseCase` so Library-open and any other caller read
 * through the one shared blob path; this port only rasterizes.
 */
interface LibraryPdfRenderPort {
    suspend fun renderPage(
        pdfBytes: ByteArray,
        pageIndex: Int,
    ): PdfPageRender?
}
