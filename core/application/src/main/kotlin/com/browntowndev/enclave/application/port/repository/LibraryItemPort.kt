package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryPinTarget
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import kotlinx.coroutines.flow.Flow

interface LibraryItemPort {
    fun observeItems(segment: LibrarySegment): Flow<List<LibraryItem>>

    fun observeAllItems(): Flow<List<LibraryItem>>

    fun observeItemsInFolder(
        segment: LibrarySegment,
        folderId: String?,
    ): Flow<List<LibraryItem>>

    suspend fun getItemById(id: String): LibraryItem?

    suspend fun findBySessionAndContentHash(
        sessionId: String,
        contentHash: String,
    ): LibraryItem?

    /**
     * Stores [item] and produces its preview once. [sidecarPreviewBytes]
     * is an Office `*.preview.pdf` twin paired by the caller (ENC-1091);
     * when present it renders the preview even over an existing asset.
     */
    suspend fun upsertItem(
        item: LibraryItem,
        sidecarPreviewBytes: ByteArray? = null,
    ): LibraryItem

    suspend fun moveItemsToFolder(
        itemIds: List<String>,
        folderId: String?,
    )

    suspend fun setPinned(
        itemId: String,
        target: LibraryPinTarget,
        pinned: Boolean,
    )

    suspend fun recordItemOpened(
        itemId: String,
        openedAt: Long,
    )

    suspend fun deleteItems(itemIds: List<String>)
}
