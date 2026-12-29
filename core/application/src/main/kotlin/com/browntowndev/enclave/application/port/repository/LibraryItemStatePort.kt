package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.library.LibraryItemState

/**
 * Owns the per-item interactive state record for living HTML documents
 * (ENC-1088). The viewer bridge is the only writer; HTML files never carry
 * state. Saves are last-write-wins by [LibraryItemState.updatedAtMillis]:
 * [saveState] returns false only when a strictly newer record exists, so an
 * equal-timestamp later write wins.
 */
interface LibraryItemStatePort {
    suspend fun getState(itemId: String): LibraryItemState?

    suspend fun saveState(state: LibraryItemState): Boolean

    /** Soft-deletes state records whose owning items were deleted (ENC-1088). */
    suspend fun deleteStatesForItems(itemIds: List<String>)
}
