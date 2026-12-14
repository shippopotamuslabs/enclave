package com.browntowndev.enclave.core.docgen

import com.browntowndev.enclave.application.port.cloud.CloudDocumentExtractorPort
import com.browntowndev.enclave.application.port.media.FileAttachmentMetadata
import com.browntowndev.enclave.application.port.media.FileAttachmentPort
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

class LocalDocumentExtractorAdapter
    @Inject
    constructor(
        private val fileAttachmentPort: FileAttachmentPort,
    ) : CloudDocumentExtractorPort {
        override suspend fun extractText(
            uri: String,
            mimeType: String,
        ): FileAttachmentMetadata {
            val metadata = fileAttachmentPort.readFileContent(uri)
            val bytes = fileAttachmentPort.readBytes(uri)

            return try {
                // Explicitly call the top-level UniFFI function
                val text =
                    com.browntowndev.enclave.core.docgen
                        .extractText(bytes, mimeType)
                metadata.copy(content = text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                metadata.copy(content = "Error extracting text: ${e.message}")
            }
        }
    }
