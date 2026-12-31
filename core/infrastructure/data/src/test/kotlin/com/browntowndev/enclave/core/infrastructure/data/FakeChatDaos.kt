package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingDao
import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ChatDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryEntity
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

// ---------------------------------------------------------------------------
// DAO fakes (relaxed-style defaults + recorded writes)
// ---------------------------------------------------------------------------

class FakeChatDao : ChatDao() {
    val upsertCalls = mutableListOf<ChatEntity>()
    val markSyncedCalls = mutableListOf<List<ChatId>>()
    var claimedForSyncResult: List<ChatEntity> = emptyList()
    var countActiveChatsResult: Int = 0
    var chatByIdResult: ChatEntity? = null

    val chatsById = LinkedHashMap<ChatId, ChatEntity>()
    private val chatsFlow = MutableStateFlow<List<ChatEntity>>(emptyList())

    private fun publish() {
        chatsFlow.value = chatsById.values.toList()
    }

    private fun put(chat: ChatEntity) {
        chatsById[chat.id] = chat
        publish()
    }

    override suspend fun upsert(chatEntity: ChatEntity): Long {
        upsertCalls += chatEntity
        put(chatEntity)
        return 1L
    }

    override suspend fun insertIfAbsent(chatEntity: ChatEntity): Long {
        if (chatsById.containsKey(chatEntity.id)) return -1L
        put(chatEntity)
        return 1L
    }

    override suspend fun update(chatEntity: ChatEntity): Int {
        if (!chatsById.containsKey(chatEntity.id)) return 0
        put(chatEntity)
        return 1
    }

    override suspend fun delete(chatEntity: ChatEntity): Int {
        if (chatsById.remove(chatEntity.id) == null) return 0
        publish()
        return 1
    }

    override fun getAllChats(): Flow<List<ChatEntity>> =
        chatsFlow.map { chats ->
            chats
                .filter { !it.deleted }
                .sortedWith(compareByDescending<ChatEntity> { it.pinned }.thenByDescending { it.lastModified })
        }

    override suspend fun countActiveChats(): Int =
        if (chatsById.isEmpty()) countActiveChatsResult else chatsById.values.count { !it.deleted }

    override suspend fun getChatById(id: ChatId): ChatEntity? =
        if (chatsById.isEmpty()) {
            chatByIdResult
        } else {
            chatsById[id]?.takeUnless { it.deleted }
        }

    override suspend fun existsByIdIncludingDeleted(id: ChatId): Boolean =
        if (chatsById.isEmpty()) {
            chatByIdResult?.id == id
        } else {
            chatsById.containsKey(id)
        }

    override suspend fun getChatsByIds(ids: List<ChatId>): List<ChatEntity> =
        ids.mapNotNull { chatsById[it]?.takeUnless { chat -> chat.deleted } }

    override suspend fun claimPending() {
        chatsById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<ChatEntity> =
        if (chatsById.isEmpty()) {
            claimedForSyncResult
        } else {
            chatsById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<ChatId>) {
        markSyncedCalls += ids
        ids.forEach { id ->
            chatsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }

    override suspend fun updatePinStatus(
        chatId: ChatId,
        timestamp: Long,
    ): Int {
        val chat = chatsById[chatId] ?: return 0
        put(chat.copy(pinned = !chat.pinned, pendingSync = 1, updatedAt = timestamp))
        return 1
    }

    override suspend fun softDeleteById(
        chatId: ChatId,
        timestamp: Long,
    ): Int {
        val chat = chatsById[chatId] ?: return 0
        put(chat.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        return 1
    }

    override suspend fun purgeDeleted(ids: List<ChatId>): Int {
        var removed = 0
        ids.forEach { id ->
            if (chatsById[id]?.deleted == true) {
                chatsById.remove(id)
                removed++
            }
        }
        if (removed > 0) publish()
        return removed
    }

    override suspend fun deleteOrphanedPlaceholders(): Int = 0

    override suspend fun updateName(
        chatId: ChatId,
        newName: String,
        timestamp: Long,
    ): Int {
        val chat = chatsById[chatId] ?: return 0
        put(chat.copy(name = newName, pendingSync = 1, updatedAt = timestamp))
        return 1
    }

    override fun searchChats(
        query: String,
        messageIds: List<MessageId>,
    ): Flow<List<ChatEntity>> =
        chatsFlow.map { chats ->
            chats.filter { chat ->
                !chat.deleted && chat.name.contains(query, ignoreCase = true)
            }
        }
}

class FakeChatSummaryDao : ChatSummaryDao() {
    var claimedForSyncResult: List<ChatSummaryEntity> = emptyList()
    val markSyncedCalls = mutableListOf<List<Long>>()

    val summariesById = LinkedHashMap<Long, ChatSummaryEntity>()
    private var nextId = 1L
    private val summariesFlow = MutableStateFlow<List<ChatSummaryEntity>>(emptyList())

    private fun publish() {
        summariesFlow.value = summariesById.values.toList()
    }

    private fun put(summary: ChatSummaryEntity): ChatSummaryEntity {
        val stored =
            if (summary.id == 0L) {
                summary.copy(id = nextId++)
            } else {
                if (summary.id >= nextId) nextId = summary.id + 1
                summary
            }
        summariesById[stored.id] = stored
        publish()
        return stored
    }

    override fun getSummaryForChat(chatId: ChatId): Flow<ChatSummaryEntity?> =
        summariesFlow.map { summaries ->
            summaries.firstOrNull { it.chatId == chatId && !it.deleted }
        }

    override suspend fun getSummaryForChatSync(chatId: ChatId): ChatSummaryEntity? =
        summariesById.values.firstOrNull { it.chatId == chatId && !it.deleted }

    override suspend fun insertOrUpdateSummary(summary: ChatSummaryEntity) {
        // REPLACE on the chat_id unique column: drop any prior row for the chat.
        summariesById.values
            .filter { it.chatId == summary.chatId && it.id != summary.id }
            .forEach { summariesById.remove(it.id) }
        put(summary)
    }

    override suspend fun getByIdSync(id: Long): ChatSummaryEntity? = summariesById[id]

    override suspend fun claimPending() {
        summariesById.values
            .filter { it.pendingSync == 1 }
            .forEach { summariesById[it.id] = it.copy(pendingSync = 2) }
        publish()
    }

    override suspend fun getClaimedForSync(): List<ChatSummaryEntity> =
        if (summariesById.isEmpty()) {
            claimedForSyncResult
        } else {
            summariesById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<Long>) {
        markSyncedCalls += ids
        ids.forEach { id ->
            summariesById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { summariesById[id] = it.copy(pendingSync = 0) }
        }
        publish()
    }

    override suspend fun softDeleteById(
        id: Long,
        timestamp: Long,
    ): Int {
        val summary = summariesById[id] ?: return 0
        summariesById[id] = summary.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)
        publish()
        return 1
    }

    override suspend fun deleteSummaryForChat(
        chatId: ChatId,
        timestamp: Long,
    ): Int {
        val targets = summariesById.values.filter { it.chatId == chatId }
        targets.forEach {
            summariesById[it.id] = it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)
        }
        if (targets.isNotEmpty()) publish()
        return targets.size
    }

    override suspend fun getSummaryByChatIdIncludingDeletedSync(chatId: ChatId): ChatSummaryEntity? =
        summariesById.values.firstOrNull { it.chatId == chatId }
}

class FakeCacChatBindingDao : CacChatBindingDao() {
    private val store = linkedMapOf<String, CacChatBindingEntity>()
    private val flows = linkedMapOf<String, MutableStateFlow<CacChatBindingEntity?>>()

    private fun flowFor(chatId: String): MutableStateFlow<CacChatBindingEntity?> =
        flows.getOrPut(chatId) { MutableStateFlow(store[chatId]) }

    private fun publish(chatId: String) {
        flowFor(chatId).value = store[chatId]
    }

    override suspend fun upsert(entity: CacChatBindingEntity): Long {
        store[entity.chatId] = entity
        publish(entity.chatId)
        return 1L
    }

    override fun observeByChatId(chatId: String): Flow<CacChatBindingEntity?> = flowFor(chatId)

    override suspend fun getByChatId(chatId: String): CacChatBindingEntity? = store[chatId]

    override suspend fun getAll(): List<CacChatBindingEntity> = store.values.toList()

    override suspend fun getPendingStops(): List<CacChatBindingEntity> = store.values.filter { it.pendingStop }

    override suspend fun markPendingStop(
        chatId: String,
        requestedAt: Long,
        updatedAt: Long,
    ): Int {
        val existing = store[chatId] ?: return 0
        store[chatId] = existing.copy(pendingStop = true, stopRequestedAt = requestedAt, updatedAt = updatedAt)
        publish(chatId)
        return 1
    }

    override suspend fun deleteByChatId(chatId: String): Int {
        val removed = store.remove(chatId) != null
        if (removed) publish(chatId)
        return if (removed) 1 else 0
    }
}
