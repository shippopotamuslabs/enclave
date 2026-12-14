package com.browntowndev.enclave.core.docgen

import com.browntowndev.enclave.application.port.docgen.DocumentGeneratorPort
import com.browntowndev.enclave.core.logging.LoggingPort
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

class LocalDocumentGeneratorAdapter
    @Inject
    constructor(
        private val loggingPort: LoggingPort,
    ) : DocumentGeneratorPort {
        override suspend fun generateWordDocument(json: String): Result<ByteArray> =
            try {
                val bytes =
                    com.browntowndev.enclave.core.docgen
                        .generateDocx(json)
                Result.success(bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                loggingPort.error("DocGenAdapter", "generateWordDocument failed", e)
                Result.failure(Exception(e.message ?: "Word generation failed", e))
            }

        override suspend fun generatePdfDocument(json: String): Result<ByteArray> =
            try {
                val bytes =
                    com.browntowndev.enclave.core.docgen
                        .generatePdf(json)
                Result.success(bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                loggingPort.error("DocGenAdapter", "generatePdfDocument failed", e)
                Result.failure(Exception(e.message ?: "PDF generation failed", e))
            }
    }
