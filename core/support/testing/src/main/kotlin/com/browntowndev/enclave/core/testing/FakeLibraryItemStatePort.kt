package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.LibraryItemStatePort
import com.browntowndev.enclave.domain.model.library.LibraryItemState

/**
 * In-memory fake for [LibraryItemStatePort] (ENC-1088) with the same
 * last-write-wins rule as production: strictly older timestamps lose.
 */
class FakeLibraryItemStatePort : LibraryItemStatePort {
    private val states: MutableMap<String, LibraryItemState> = mutableMapOf()

    val saveRequests: MutableList<LibraryItemState> = mutableListOf()

    var failure: Throwable? = null

    override suspend fun getState(itemId: String): LibraryItemState? {
        failure?.let { throw it }
        return states[itemId]
    }

    override suspend fun saveState(state: LibraryItemState): Boolean {
        saveRequests += state
        failure?.let { throw it }
        val existing = states[state.itemId]
        if (existing != null && state.updatedAtMillis < existing.updatedAtMillis) return false
        states[state.itemId] = state
        return true
    }

    override suspend fun deleteStatesForItems(itemIds: List<String>) {
        itemIds.forEach { itemId -> states.remove(itemId) }
    }
}
