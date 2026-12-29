package com.browntowndev.enclave.application.port.repository

/** One rendered PDF page for the paged document viewer (ENC-1088). */
class PdfPageRender(
    val pngBytes: ByteArray,
    val pageCount: Int,
)

/**
 * Renders decrypted LibraryItem PDF pages on demand for the fullscreen
 * viewer. Callers resolve the item and pass its decrypted local URI, the
 * same read path [ReadLibraryItemBytesUseCase] uses for HTML (ENC-1088).
 */
interface LibraryPdfRenderPort {
    suspend fun renderPage(
        localUri: String,
        pageIndex: Int,
    ): PdfPageRender?
}
