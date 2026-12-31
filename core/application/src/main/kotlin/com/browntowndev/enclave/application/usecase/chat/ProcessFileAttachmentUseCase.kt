package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.media.FileAttachmentMetadata
import com.browntowndev.enclave.application.port.media.FileAttachmentPort
import javax.inject.Inject

/**
 * Use case for processing file attachments.
 */
open class ProcessFileAttachmentUseCase
    @Inject
    constructor(
        private val fileAttachmentPort: FileAttachmentPort,
    ) {
        /**
         * Reads the file at the given URI and returns its metadata and text content.
         * @param uri The URI of the file to process.
         * @return [FileAttachmentMetadata] containing the file name and content.
         */
        open suspend operator fun invoke(uri: String): FileAttachmentMetadata =
            fileAttachmentPort.readFileContent(uri)
    }
