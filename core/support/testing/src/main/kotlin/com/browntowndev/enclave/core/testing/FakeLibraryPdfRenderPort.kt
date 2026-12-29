package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.LibraryPdfRenderPort
import com.browntowndev.enclave.application.port.repository.PdfPageRender

/** Recording fake for [LibraryPdfRenderPort] (ENC-1088). Returns a copy per render. */
class FakeLibraryPdfRenderPort : LibraryPdfRenderPort {
    val requests: MutableList<Pair<String, Int>> = mutableListOf()

    var pageCount: Int = 3

    var pngBytes: ByteArray = byteArrayOf(1, 2, 3)

    var failure: Throwable? = null

    override suspend fun renderPage(
        localUri: String,
        pageIndex: Int,
    ): PdfPageRender? {
        requests += localUri to pageIndex
        failure?.let { throw it }
        if (pageIndex !in 0 until pageCount) return null
        return PdfPageRender(pngBytes = pngBytes.copyOf(), pageCount = pageCount)
    }
}
