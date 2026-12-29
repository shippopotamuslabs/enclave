package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.LibraryItemStatePort
import com.browntowndev.enclave.application.port.repository.LibraryPdfRenderPort
import com.browntowndev.enclave.application.port.repository.PdfPageRender
import com.browntowndev.enclave.domain.model.library.LibraryItemState

/**
 * In-memory fake for [LibraryItemStatePort] (ENC-1088) with the same
 * last-write-wins rule as production: equal-or-older timestamps lose.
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
        if (existing != null && state.updatedAtMillis <= existing.updatedAtMillis) return false
        states[state.itemId] = state
        return true
    }

    override suspend fun deleteStatesForItems(itemIds: List<String>) {
        itemIds.forEach { itemId -> states.remove(itemId) }
    }
}

/** Recording fake for [LibraryPdfRenderPort] (ENC-1088). */
class FakeLibraryPdfRenderPort : LibraryPdfRenderPort {
    val requests: MutableList<Pair<String, Int>> = mutableListOf()

    var pageCount: Int = 3

    var pngBytes: ByteArray = byteArrayOf(1, 2, 3)

    var failure: Throwable? = null

    override suspend fun renderPage(
        itemId: String,
        pageIndex: Int,
    ): PdfPageRender? {
        requests += itemId to pageIndex
        failure?.let { throw it }
        if (pageIndex !in 0 until pageCount) return null
        return PdfPageRender(pngBytes = pngBytes, pageCount = pageCount)
    }
}
