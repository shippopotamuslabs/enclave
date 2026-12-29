package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.LibraryItemPort
import com.browntowndev.enclave.application.port.repository.LibraryStateWriteRejectedException
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryItemState
import com.browntowndev.enclave.domain.model.library.LibraryPinTarget
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakeLibraryItemPort : LibraryItemPort {
    internal val itemsState = MutableStateFlow<List<LibraryItem>>(emptyList())

    var failure: Throwable? = null

    /** When true, [upsertItemWithState] rejects the state write and stores nothing. */
    var stateWriteRejected: Boolean = false

    /** Optional state fake the atomic path writes through (test wiring). */
    var atomicStatePort: FakeLibraryItemStatePort? = null


    override fun observeItems(segment: LibrarySegment): Flow<List<LibraryItem>> =
        itemsState.map { list -> list.filter { it.segment == segment }.sortedByDescending { it.createdAt } }

    override fun observeAllItems(): Flow<List<LibraryItem>> =
        itemsState.map { list -> list.sortedByDescending { it.createdAt } }

    override fun observeItemsInFolder(
        segment: LibrarySegment,
        folderId: String?,
    ): Flow<List<LibraryItem>> =
        itemsState.map { list ->
            list
                .filter { it.segment == segment && it.folderId == folderId }
                .sortedByDescending { it.createdAt }
        }

    override suspend fun getItemById(id: String): LibraryItem? {
        failure?.let { throw it }
        return itemsState.value.firstOrNull { it.id == id }
    }

    override suspend fun findBySessionAndContentHash(
        sessionId: String,
        contentHash: String,
    ): LibraryItem? {
        failure?.let { throw it }
        return itemsState.value.firstOrNull {
            it.provenance.sessionId == sessionId && it.contentHash == contentHash
        }
    }

    val upsertSidecarBytes = mutableListOf<ByteArray?>()

    override suspend fun upsertItem(
        item: LibraryItem,
        sidecarPreviewBytes: ByteArray?,
        state: LibraryItemState?,
    ): LibraryItem {
        if (state != null) {
            if (stateWriteRejected) throw LibraryStateWriteRejectedException("rejected by fake toggle")
            if (atomicStatePort?.saveState(state) == false) {
                throw LibraryStateWriteRejectedException("stale state write in fake")
            }
        }
        upsertSidecarBytes += sidecarPreviewBytes
        failure?.let { throw it }
        val existingIndex = itemsState.value.indexOfFirst { it.id == item.id }
        itemsState.value =
            if (existingIndex >= 0) {
                itemsState.value.toMutableList().apply { set(existingIndex, item) }
            } else {
                itemsState.value + item
            }
        return item
    }

    override suspend fun moveItemsToFolder(
        itemIds: List<String>,
        folderId: String?,
    ) {
        failure?.let { throw it }
        val idSet = itemIds.toSet()
        itemsState.value =
            itemsState.value.map { item ->
                if (item.id in idSet) item.copy(folderId = folderId) else item
            }
    }

    override suspend fun setPinned(
        itemId: String,
        target: LibraryPinTarget,
        pinned: Boolean,
    ) {
        failure?.let { throw it }
        itemsState.value =
            itemsState.value.map { item ->
                if (item.id == itemId) {
                    when (target) {
                        LibraryPinTarget.LIBRARY -> item.copy(pinnedInLibrary = pinned)
                        LibraryPinTarget.HISTORY -> item.copy(pinnedToHistory = pinned)
                    }
                } else {
                    item
                }
            }
    }

    override suspend fun recordItemOpened(
        itemId: String,
        openedAt: Long,
        chatId: com.browntowndev.enclave.domain.model.chat.ChatId?,
        messageId: com.browntowndev.enclave.domain.model.chat.MessageId?,
    ) {
        failure?.let { throw it }
        itemsState.value =
            itemsState.value.map { item ->
                if (item.id == itemId) {
                    val stamped = item.copy(lastOpenedAt = openedAt)
                    if (chatId == null) {
                        stamped
                    } else {
                        stamped.copy(provenance = stamped.provenance.copy(chatId = chatId, messageId = messageId))
                    }
                } else {
                    item
                }
            }
    }

    override suspend fun deleteItems(itemIds: List<String>) {
        failure?.let { throw it }
        val idSet = itemIds.toSet()
        itemsState.value = itemsState.value.filterNot { it.id in idSet }
    }
}

fun FakeLibraryItemPort.seed(vararg items: LibraryItem) {
    itemsState.value = items.toList()
}

fun FakeLibraryItemPort.snapshot(): List<LibraryItem> = itemsState.value

fun FakeLibraryItemPort.clear() {
    itemsState.value = emptyList()
    failure = null
}

fun FakeLibraryItemPort.clearFolderMembership(folderId: String) {
    itemsState.value =
        itemsState.value.map { item ->
            if (item.folderId == folderId) item.copy(folderId = null) else item
        }
}
