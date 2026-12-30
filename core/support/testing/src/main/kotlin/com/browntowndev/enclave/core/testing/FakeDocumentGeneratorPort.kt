package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.docgen.DocumentGeneratorPort

/** Recording fake for [DocumentGeneratorPort]: seeded bytes/failure, records every JSON input. */
class FakeDocumentGeneratorPort : DocumentGeneratorPort {
    val pdfRequests: MutableList<String> = mutableListOf()
    val wordRequests: MutableList<String> = mutableListOf()

    var pdfBytes: ByteArray = byteArrayOf(37, 80, 68, 70)

    var wordBytes: ByteArray = byteArrayOf(80, 75, 3, 4)

    var pdfFailure: Throwable? = null

    var wordFailure: Throwable? = null

    override suspend fun generateWordDocument(json: String): Result<ByteArray> {
        wordRequests += json
        wordFailure?.let { return Result.failure(it) }
        return Result.success(wordBytes.copyOf())
    }

    override suspend fun generatePdfDocument(json: String): Result<ByteArray> {
        pdfRequests += json
        pdfFailure?.let { return Result.failure(it) }
        return Result.success(pdfBytes.copyOf())
    }
}
