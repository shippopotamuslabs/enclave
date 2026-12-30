package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.LibraryPdfRenderPort
import com.browntowndev.enclave.application.port.repository.PdfPageRender

/** One recorded render request: the exact bytes handed to the port and the page. */
data class FakePdfRenderRequest(
    val pdfBytes: ByteArray,
    val pageIndex: Int,
) {
    override fun equals(other: Any?): Boolean =
        other is FakePdfRenderRequest && pageIndex == other.pageIndex && pdfBytes.contentEquals(other.pdfBytes)

    override fun hashCode(): Int = 31 * pdfBytes.contentHashCode() + pageIndex
}

/** Recording fake for [LibraryPdfRenderPort] (ENC-1088). Returns a copy per render. */
class FakeLibraryPdfRenderPort : LibraryPdfRenderPort {
    val requests: MutableList<FakePdfRenderRequest> = mutableListOf()

    var pageCount: Int = 3

    var pngBytes: ByteArray = byteArrayOf(1, 2, 3)

    var failure: Throwable? = null

    /** When set, every render returns null (unloadable/corrupt document). */
    var returnsNull: Boolean = false

    override suspend fun renderPage(
        pdfBytes: ByteArray,
        pageIndex: Int,
    ): PdfPageRender? {
        requests += FakePdfRenderRequest(pdfBytes = pdfBytes.copyOf(), pageIndex = pageIndex)
        failure?.let { throw it }
        if (returnsNull) return null
        if (pageIndex !in 0 until pageCount) return null
        return PdfPageRender(pngBytes = pngBytes.copyOf(), pageCount = pageCount)
    }
}
