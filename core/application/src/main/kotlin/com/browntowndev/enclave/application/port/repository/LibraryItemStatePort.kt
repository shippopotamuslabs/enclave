package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.library.LibraryItemState

/**
 * Owns the per-item interactive state record for living HTML documents
 * (ENC-1088). The viewer bridge is the only writer; HTML files never carry
 * state. Saves are last-write-wins by [LibraryItemState.updatedAtMillis]:
 * [saveState] returns false when an equal-or-newer record already exists.
 */
interface LibraryItemStatePort {
    suspend fun getState(itemId: String): LibraryItemState?

    suspend fun saveState(state: LibraryItemState): Boolean

    /** Soft-deletes state records whose owning items were deleted (ENC-1088). */
    suspend fun deleteStatesForItems(itemIds: List<String>)
}

/** One rendered PDF page for the paged document viewer (ENC-1088). */
class PdfPageRender(
    val pngBytes: ByteArray,
    val pageCount: Int,
)

/** Renders decrypted LibraryItem PDF pages on demand for the fullscreen viewer. */
interface LibraryPdfRenderPort {
    suspend fun renderPage(
        itemId: String,
        pageIndex: Int,
    ): PdfPageRender?
}
