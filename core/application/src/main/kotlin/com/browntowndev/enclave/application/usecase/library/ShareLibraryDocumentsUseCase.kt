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
 * sheet port. Items without readable bytes are skipped; the return value
 * is the number actually shared so callers can surface partial skips.
 * File names gain a real extension from the MIME type when the title does
 * not already end in a short extension.
 */
class ShareLibraryDocumentsUseCase
    @Inject
    constructor(
        private val readLibraryItemBytes: ReadLibraryItemBytesUseCase,
        private val shareMediaPort: ShareMediaPort,
    ) {
        suspend operator fun invoke(inputs: List<ShareLibraryDocumentInput>): Int {
            val toShare = mutableListOf<ShareDocumentBytesInput>()
            inputs.forEach { input ->
                val bytes = readLibraryItemBytes(input.itemId) ?: return@forEach
                toShare +=
                    ShareDocumentBytesInput(
                        suggestedFileName = shareFileName(input.fileName, input.mimeType),
                        mimeType = input.mimeType,
                        bytes = bytes,
                    )
            }
            if (toShare.isNotEmpty()) shareMediaPort.shareDocumentBytes(toShare)
            return toShare.size
        }
    }

internal fun shareFileName(
    title: String,
    mimeType: String,
): String {
    val dot = title.lastIndexOf('.')
    if (dot > 0 && dot < title.length - 1 && title.length - dot <= 6) return title
    val subtype = mimeType.substringAfter('/').substringBefore(';').trim().lowercase()
    val extension =
        when (subtype) {
            "plain" -> "txt"
            "markdown" -> "md"
            "vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
            "vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
            "vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
            "msword" -> "doc"
            else -> subtype.takeIf { it.matches(Regex("[a-z0-9]+")) }
        }
    return if (extension == null) title else "$title.$extension"
}
