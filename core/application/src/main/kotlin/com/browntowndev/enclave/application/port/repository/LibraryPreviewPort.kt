package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.library.LibraryItem

/** One preview-production request for a freshly ingested [LibraryItem]. */
class LibraryPreviewRequest(
    val item: LibraryItem,
    /**
     * Bytes of a paired `*.preview.pdf` sidecar (Office CAC artifacts). When
     * present, page 1 of these bytes is the preview source instead of the
     * primary file.
     */
    val sidecarPreviewBytes: ByteArray? = null,
)

/** What one ingest preview produced. Display code renders these, never re-renders. */
sealed interface LibraryPreviewOutcome {
    /** Encrypted preview asset stored on the item ([LibraryItem.previewUri]). */
    data class Asset(
        val previewUri: String,
    ) : LibraryPreviewOutcome

    /** Text excerpt stored on the item ([LibraryItem.extractedText]). */
    data class TextExcerpt(
        val excerpt: String,
    ) : LibraryPreviewOutcome

    /** No asset: surfaces show the clean type tile. */
    data object TypeTile : LibraryPreviewOutcome
}

/**
 * The single preview-production entry point (ENC-1089). The ingest path calls
 * this once per item; chat cards and Library grids only consume the stored
 * asset or excerpt. Implementations store the result on the item row and
 * return [LibraryPreviewOutcome.TypeTile] for locked, missing, or corrupt
 * content instead of throwing.
 */
interface LibraryPreviewPort {
    suspend fun generatePreview(request: LibraryPreviewRequest): LibraryPreviewOutcome
}
