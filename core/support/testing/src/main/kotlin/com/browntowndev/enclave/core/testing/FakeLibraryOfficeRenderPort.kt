package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.LibraryOfficeRenderPort
import com.browntowndev.enclave.application.port.repository.OfficeDocumentRenderResult

/** One recorded Office render request: a copy of the exact bytes and MIME type passed to the port. */
data class FakeOfficeRenderRequest(
    val bytes: ByteArray,
    val mimeType: String,
) {
    override fun equals(other: Any?): Boolean =
        other is FakeOfficeRenderRequest && mimeType == other.mimeType && bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = 31 * bytes.contentHashCode() + mimeType.hashCode()
}

/** Recording fake for [LibraryOfficeRenderPort] (ENC-1486). */
class FakeLibraryOfficeRenderPort : LibraryOfficeRenderPort {
    val requests: MutableList<FakeOfficeRenderRequest> = mutableListOf()

    var result: OfficeDocumentRenderResult =
        OfficeDocumentRenderResult.Rendered("<!DOCTYPE html><html><head></head><body>Office document</body></html>")

    var failure: Throwable? = null

    override suspend fun renderToHtml(
        bytes: ByteArray,
        mimeType: String,
    ): OfficeDocumentRenderResult {
        requests += FakeOfficeRenderRequest(bytes = bytes.copyOf(), mimeType = mimeType)
        failure?.let { throw it }
        return result
    }
}
