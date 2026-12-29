package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.media.ShareMediaPort
import com.browntowndev.enclave.domain.model.media.ShareDocumentBytesInput
import javax.inject.Inject

/** One document to share by the Library documents share action (ENC-1086). */
data class ShareLibraryDocumentInput(
    val itemId: String,
    val fileName: String,
    val mimeType: String,
)

/**
 * Shares Library documents by decrypted bytes (ENC-1086): reads each item
 * through [ReadLibraryItemBytesUseCase] and hands the bytes to the share
 * sheet port. Items without readable bytes are skipped.
 */
class ShareLibraryDocumentsUseCase
    @Inject
    constructor(
        private val readLibraryItemBytes: ReadLibraryItemBytesUseCase,
        private val shareMediaPort: ShareMediaPort,
    ) {
        suspend operator fun invoke(inputs: List<ShareLibraryDocumentInput>) {
            val toShare = mutableListOf<ShareDocumentBytesInput>()
            inputs.forEach { input ->
                val bytes = readLibraryItemBytes(input.itemId) ?: return@forEach
                toShare +=
                    ShareDocumentBytesInput(
                        suggestedFileName = input.fileName,
                        mimeType = input.mimeType,
                        bytes = bytes,
                    )
            }
            if (toShare.isNotEmpty()) shareMediaPort.shareDocumentBytes(toShare)
        }
    }
