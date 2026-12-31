package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemMutationDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemSyncDao
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakeLibraryItemStore {
    val itemsById = LinkedHashMap<String, LibraryItemEntity>()
    val insertedItems = mutableListOf<LibraryItemEntity>()
    val updatedItems = mutableListOf<LibraryItemEntity>()
    var claimedForSyncResult: List<LibraryItemEntity> = emptyList()

    /** Message-to-chat linkage for `observeDocgenItemsByChatId` / `softDeleteDocgenByChatId` joins. */
    val chatIdsByMessageId = mutableMapOf<MessageId, ChatId>()

    val itemsFlow = MutableStateFlow<List<LibraryItemEntity>>(emptyList())

    fun publish() {
        itemsFlow.value = itemsById.values.toList()
    }

    fun put(item: LibraryItemEntity) {
        itemsById[item.id] = item
        publish()
    }
}

open class FakeLibraryItemDao(
    val store: FakeLibraryItemStore = FakeLibraryItemStore(),
) : LibraryItemDao {
    override fun observeItems(segment: String?): Flow<List<LibraryItemEntity>> =
        store.itemsFlow.map { stored ->
            stored
                .filter { !it.deleted && (segment == null || it.segment == segment) }
                .sortedByDescending { it.createdAt }
        }

    override fun observeItemsInFolder(
        segment: String,
        folderId: String?,
    ): Flow<List<LibraryItemEntity>> =
        store.itemsFlow.map { stored ->
            stored
                .filter {
                    !it.deleted &&
                        it.segment == segment &&
                        ((folderId == null && it.folderId == null) || it.folderId == folderId)
                }.sortedByDescending { it.createdAt }
        }

    override fun observeDocgenItemsByChatId(chatId: ChatId): Flow<List<LibraryItemEntity>> =
        store.itemsFlow.map { stored ->
            stored
                .filter {
                    (it.sourceKind == "DOCGEN" || it.sourceKind == "CAC") && !it.deleted &&
                        (it.chatId == chatId || store.chatIdsByMessageId[it.messageId] == chatId)
                }.sortedBy { it.createdAt }
        }

    override fun observeDocgenItemsByMessageId(messageId: MessageId): Flow<List<LibraryItemEntity>> =
        store.itemsFlow.map { stored ->
            stored
                .filter { it.messageId == messageId && it.sourceKind == "DOCGEN" && !it.deleted }
                .sortedBy { it.createdAt }
        }

    override suspend fun getItemById(id: String): LibraryItemEntity? = store.itemsById[id]?.takeUnless { it.deleted }

    override suspend fun findBySessionAndContentHash(
        sessionId: String,
        contentHash: String,
    ): LibraryItemEntity? =
        store.itemsById.values.firstOrNull {
            !it.deleted && it.sessionId == sessionId && it.contentHash == contentHash
        }

    override suspend fun insertItem(item: LibraryItemEntity) {
        store.insertedItems += item
        store.put(item)
    }

    override suspend fun updateItem(item: LibraryItemEntity) {
        store.updatedItems += item
        store.put(item)
    }

    override suspend fun getAllActiveIdsBySegment(segment: String): List<String> =
        store.itemsById.values
            .filter { !it.deleted && it.segment == segment }
            .map { it.id }

    override suspend fun getAllActiveIdsBySegmentAndSource(
        segment: String,
        sourceKind: String,
    ): List<String> =
        store.itemsById.values
            .filter { !it.deleted && it.segment == segment && it.sourceKind == sourceKind }
            .map { it.id }
}

class FakeLibraryItemMutationDao(
    val store: FakeLibraryItemStore = FakeLibraryItemStore(),
) : LibraryItemMutationDao {
    override suspend fun updateFolderForItems(
        itemIds: List<String>,
        folderId: String?,
        timestamp: Long,
    ) {
        itemIds.forEach { id ->
            store.itemsById[id]?.let {
                store.put(it.copy(folderId = folderId, pendingSync = 1, updatedAt = timestamp))
            }
        }
    }

    override suspend fun clearFolderForItems(
        folderId: String,
        timestamp: Long,
    ) {
        store.itemsById.values
            .filter { it.folderId == folderId }
            .forEach { store.put(it.copy(folderId = null, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun setPinned(
        itemId: String,
        pinTarget: String,
        pinned: Boolean,
        timestamp: Long,
    ) {
        store.itemsById[itemId]?.let {
            val updated =
                when (pinTarget) {
                    "LIBRARY" -> it.copy(pinnedInLibrary = pinned, pendingSync = 1, updatedAt = timestamp)
                    "HISTORY" -> it.copy(pinnedToHistory = pinned, pendingSync = 1, updatedAt = timestamp)
                    else -> it
                }
            store.put(updated)
        }
    }

    override suspend fun updateLastOpenedAt(
        itemId: String,
        openedAt: Long,
        chatId: ChatId?,
        messageId: MessageId?,
        timestamp: Long,
    ) {
        store.itemsById[itemId]?.takeUnless { it.deleted }?.let {
            store.put(
                if (chatId == null) {
                    it.copy(lastOpenedAt = openedAt)
                } else {
                    it.copy(
                        lastOpenedAt = openedAt,
                        chatId = chatId,
                        messageId = messageId,
                        updatedAt = timestamp,
                    )
                },
            )
        }
    }

    override suspend fun updateTargetFormat(
        itemId: String,
        targetFormat: MimeType,
        mimeType: String,
        timestamp: Long,
    ) {
        store.itemsById[itemId]?.let {
            store.put(
                it.copy(
                    targetFormat = targetFormat,
                    mimeType = mimeType,
                    modifiedAt = timestamp,
                    pendingSync = 1,
                    updatedAt = timestamp,
                ),
            )
        }
    }

    override suspend fun softDeleteByIds(
        itemIds: List<String>,
        timestamp: Long,
    ) {
        itemIds.forEach { id ->
            store.itemsById[id]?.let {
                store.put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
            }
        }
    }

    override suspend fun softDeleteDocgenByMessageId(
        messageId: MessageId,
        timestamp: Long,
    ) {
        store.itemsById.values
            .filter { it.messageId == messageId && it.sourceKind == "DOCGEN" && !it.deleted }
            .forEach { store.put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun softDeleteDocgenByChatId(
        chatId: ChatId,
        timestamp: Long,
    ) {
        store.itemsById.values
            .filter {
                it.sourceKind == "DOCGEN" &&
                    !it.deleted &&
                    (it.chatId == chatId || store.chatIdsByMessageId[it.messageId] == chatId)
            }.forEach { store.put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun softDeleteAllBySourceKind(
        sourceKind: String,
        timestamp: Long,
    ) {
        store.itemsById.values
            .filter { it.sourceKind == sourceKind && !it.deleted }
            .forEach { store.put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        var removed = false
        ids.forEach { id ->
            if (store.itemsById[id]?.deleted == true) {
                store.itemsById.remove(id)
                removed = true
            }
        }
        if (removed) store.publish()
    }
}

/** In-memory [LibraryItemStateDao] fake (ENC-1088) mirroring the Room queries. */
class FakeLibraryItemStateDao : LibraryItemStateDao {
    val statesByItemId: MutableMap<String, LibraryItemStateEntity> = mutableMapOf()

    override suspend fun getStateByItemId(itemId: String): LibraryItemStateEntity? =
        statesByItemId[itemId]?.takeIf { it.deleted == 0 }

    override suspend fun getStateIncludingDeleted(itemId: String): LibraryItemStateEntity? = statesByItemId[itemId]

    override suspend fun claimPendingStates() {
        statesByItemId.values
            .filter { it.pendingSync == 1 }
            .forEach { statesByItemId[it.itemId] = it.copy(syncStatus = "CLAIMED") }
    }

    override suspend fun getClaimedStates(): List<LibraryItemStateEntity> =
        statesByItemId.values.filter { it.syncStatus == "CLAIMED" }

    override suspend fun markStateSynced(
        itemId: String,
        claimedUpdatedAt: Long,
    ) {
        val current = statesByItemId[itemId]
        if (current != null && current.syncStatus == "CLAIMED" && current.updatedAt == claimedUpdatedAt) {
            statesByItemId[itemId] = current.copy(pendingSync = 0, syncStatus = "SYNCED")
        }
    }

    override suspend fun softDeleteStatesForItems(
        itemIds: List<String>,
        timestamp: Long,
    ) {
        itemIds.forEach { itemId ->
            statesByItemId[itemId]?.let {
                statesByItemId[itemId] =
                    it.copy(deleted = 1, pendingSync = 1, syncStatus = "LOCAL_ONLY", updatedAt = timestamp)
            }
        }
    }

    override suspend fun updateStateIfNewer(
        itemId: String,
        stateJson: String?,
        updatedAt: Long,
        deleted: Int,
        pendingSync: Int,
    ): Int {
        val existing = statesByItemId[itemId] ?: return 0
        if (updatedAt < existing.updatedAt) return 0
        statesByItemId[itemId] =
            existing.copy(
                stateJson = stateJson,
                updatedAt = updatedAt,
                pendingSync = pendingSync,
                syncStatus = if (pendingSync == 1) "LOCAL_ONLY" else "SYNCED",
                deleted = deleted,
            )
        return 1
    }

    override suspend fun insertStateIfAbsent(entity: LibraryItemStateEntity): Long {
        if (entity.itemId in statesByItemId) return -1L
        statesByItemId[entity.itemId] = entity
        return 1L
    }

    override suspend fun hardDeleteStatesForItems(itemIds: List<String>) {
        itemIds.forEach { itemId -> statesByItemId.remove(itemId) }
    }
}

class FakeLibraryItemSyncDao(
    val store: FakeLibraryItemStore = FakeLibraryItemStore(),
) : LibraryItemSyncDao {
    override suspend fun claimPendingBySegment(segment: String) {
        store.itemsById.values
            .filter { it.pendingSync == 1 && it.segment == segment }
            .forEach { store.put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSyncBySegment(segment: String): List<LibraryItemEntity> =
        if (store.itemsById.isEmpty()) {
            store.claimedForSyncResult.filter { it.segment == segment }
        } else {
            store.itemsById.values.filter { it.pendingSync == 2 && it.segment == segment }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            store.itemsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { store.put(it.copy(pendingSync = 0)) }
        }
    }

    override suspend fun getAllBySyncStatus(syncStatus: String): List<LibraryItemEntity> =
        store.itemsById.values.filter { it.syncStatus == syncStatus && !it.deleted }

    override suspend fun getUploadedWithPreviewMissingRemote(): List<LibraryItemEntity> =
        store.itemsById.values.filter {
            it.syncStatus == "UPLOADED" && !it.deleted && it.previewUri != null && it.remotePreviewUrl == null
        }

    override suspend fun getAllPendingDeletions(): List<LibraryItemEntity> =
        store.itemsById.values.filter {
            it.deleted && it.syncStatus != "DELETED" && it.syncStatus != "LOCAL_ONLY"
        }

    override suspend fun markCloudDeleted(id: String) {
        store.itemsById[id]?.let { store.put(it.copy(syncStatus = "DELETED")) }
    }

    override suspend fun updateStagingUrl(
        id: String,
        url: String?,
    ) {
        store.itemsById[id]?.let { store.put(it.copy(stagingRemoteUrl = url)) }
    }

    override suspend fun markUploaded(
        id: String,
        remoteUrl: String,
        updatedAt: Long,
        remotePreviewUrl: String?,
    ) {
        store.itemsById[id]?.let {
            store.put(
                it.copy(
                    remoteUrl = remoteUrl,
                    remotePreviewUrl = remotePreviewUrl ?: it.remotePreviewUrl,
                    stagingRemoteUrl = null,
                    syncStatus = "UPLOADED",
                    pendingSync = 1,
                    updatedAt = updatedAt,
                ),
            )
        }
    }

    override suspend fun markPreviewUploaded(
        id: String,
        remotePreviewUrl: String,
        updatedAt: Long,
    ) {
        store.itemsById[id]?.let {
            store.put(it.copy(remotePreviewUrl = remotePreviewUrl, pendingSync = 1, updatedAt = updatedAt))
        }
    }

    override suspend fun updateLocalUri(
        id: String,
        localUri: String,
    ) {
        store.itemsById[id]?.let { store.put(it.copy(localUri = localUri)) }
    }

    override suspend fun updatePreviewUri(
        id: String,
        previewUri: String,
        updatedAt: Long,
    ) {
        store.itemsById[id]?.let { store.put(it.copy(previewUri = previewUri, updatedAt = updatedAt)) }
    }

    override suspend fun updateExtractedText(
        id: String,
        extractedText: String,
        updatedAt: Long,
    ) {
        store.itemsById[id]?.let { store.put(it.copy(extractedText = extractedText, pendingSync = 1, updatedAt = updatedAt)) }
    }

    override suspend fun markUploadFailed(
        id: String,
        updatedAt: Long,
    ) {
        store.itemsById[id]?.let { store.put(it.copy(syncStatus = "FAILED", updatedAt = updatedAt)) }
    }
}

class FakeLibraryFolderDao : LibraryFolderDao {
    var claimedForSyncResult: List<LibraryFolderEntity> = emptyList()

    val foldersById = LinkedHashMap<String, LibraryFolderEntity>()
    private val foldersFlow = MutableStateFlow<List<LibraryFolderEntity>>(emptyList())

    private fun publish() {
        foldersFlow.value = foldersById.values.toList()
    }

    private fun put(folder: LibraryFolderEntity) {
        foldersById[folder.id] = folder
        publish()
    }

    override fun observeFolders(segment: String?): Flow<List<LibraryFolderEntity>> =
        foldersFlow.map { folders ->
            folders.filter { !it.deleted && (segment == null || it.segment == segment) }.sortedBy { it.name }
        }

    override suspend fun getFolderById(id: String): LibraryFolderEntity? = foldersById[id]?.takeUnless { it.deleted }

    override suspend fun existsByIdIncludingDeleted(id: String): Boolean = foldersById.containsKey(id)

    override suspend fun upsertFolder(
        id: String,
        name: String,
        segment: String,
        createdAt: Long,
        updatedAt: Long,
        pendingSync: Int,
        deleted: Boolean,
    ) {
        val existing = foldersById[id]
        val next =
            existing?.copy(
                name = name,
                segment = segment,
                updatedAt = updatedAt,
                pendingSync = pendingSync,
                deleted = deleted,
            ) ?: LibraryFolderEntity(
                id = id,
                name = name,
                segment = segment,
                createdAt = createdAt,
                updatedAt = updatedAt,
                pendingSync = pendingSync,
                deleted = deleted,
            )
        put(next)
    }

    override suspend fun updateFolderName(
        id: String,
        name: String,
        timestamp: Long,
    ): Int {
        val existing = foldersById[id]?.takeUnless { it.deleted } ?: return 0
        put(existing.copy(name = name, pendingSync = 1, updatedAt = timestamp))
        return 1
    }

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        foldersById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        ids.forEach { id ->
            if (foldersById[id]?.deleted == true) foldersById.remove(id)
        }
        publish()
    }

    override suspend fun claimPendingAll() {
        foldersById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSyncAll(): List<LibraryFolderEntity> =
        if (foldersById.isEmpty()) {
            claimedForSyncResult
        } else {
            foldersById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            foldersById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}
