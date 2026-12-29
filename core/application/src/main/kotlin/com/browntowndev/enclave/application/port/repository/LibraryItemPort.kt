package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryItemState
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
     * When [state] is present the item row and state row publish in one
     * transaction with a single sync trigger after commit (ENC-1096
     * atomic swap); a stale state write throws
     * [LibraryStateWriteRejectedException] and nothing is written.
     */
    suspend fun upsertItem(
        item: LibraryItem,
        sidecarPreviewBytes: ByteArray? = null,
        state: LibraryItemState? = null,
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

    /**
     * Stamps the opened marker ([openedAt]) for [itemId]. With [chatId]
     * set this is the ENC-1093 chat-attach update: provenance chat/message
     * move to the attaching message (null clears any foreign message) in
     * the same targeted write. No body columns, preview, or sync flag
     * change; soft-deleted rows stay untouched.
     */
    suspend fun recordItemOpened(
        itemId: String,
        openedAt: Long,
        chatId: ChatId? = null,
        messageId: MessageId? = null,
    )

    suspend fun deleteItems(itemIds: List<String>)
}

/** Thrown when an atomic item+state publish loses last-write-wins (ENC-1096). */
class LibraryStateWriteRejectedException(
    message: String,
) : Exception(message)
