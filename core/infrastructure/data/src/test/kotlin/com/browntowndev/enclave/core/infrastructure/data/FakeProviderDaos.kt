package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceEntity
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class FakeTtsProviderDao : TtsProviderDao {
    var claimedForSyncResult: List<TtsProviderEntity> = emptyList()

    val providersById = LinkedHashMap<String, TtsProviderEntity>()
    private val providersFlow = MutableStateFlow<List<TtsProviderEntity>>(emptyList())

    private fun publish() {
        providersFlow.value = providersById.values.toList()
    }

    private fun put(entity: TtsProviderEntity) {
        providersById[entity.id] = entity
        publish()
    }

    override fun getTtsProviders(): Flow<List<TtsProviderEntity>> = providersFlow.map { providers -> providers.filter { !it.deleted } }

    override suspend fun getTtsProvidersSync(): List<TtsProviderEntity> = providersById.values.filter { !it.deleted }

    override suspend fun getTtsProvider(id: String): TtsProviderEntity? = providersById[id]?.takeUnless { it.deleted }

    override suspend fun existsByIdIncludingDeleted(id: String): Boolean = providersById.containsKey(id)

    override suspend fun upsertTtsProvider(entity: TtsProviderEntity) = put(entity)

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        providersById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        ids.forEach { id ->
            if (providersById[id]?.deleted == true) providersById.remove(id)
        }
        publish()
    }

    override suspend fun claimPending() {
        providersById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<TtsProviderEntity> =
        if (providersById.isEmpty()) {
            claimedForSyncResult
        } else {
            providersById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            providersById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeLiveVoiceProviderDao : LiveVoiceProviderDao {
    var claimedForSyncResult: List<LiveVoiceProviderEntity> = emptyList()

    val providersById = LinkedHashMap<String, LiveVoiceProviderEntity>()
    private val providersFlow = MutableStateFlow<List<LiveVoiceProviderEntity>>(emptyList())

    private fun publish() {
        providersFlow.value = providersById.values.toList()
    }

    private fun put(entity: LiveVoiceProviderEntity) {
        providersById[entity.id] = entity
        publish()
    }

    override fun getLiveVoiceProviders(): Flow<List<LiveVoiceProviderEntity>> =
        providersFlow.map { providers -> providers.filter { !it.deleted } }

    override suspend fun getLiveVoiceProvidersSync(): List<LiveVoiceProviderEntity> = providersById.values.filter { !it.deleted }

    override suspend fun getLiveVoiceProvider(id: String): LiveVoiceProviderEntity? = providersById[id]?.takeUnless { it.deleted }

    override suspend fun existsByIdIncludingDeleted(id: String): Boolean = providersById.containsKey(id)

    override suspend fun upsertLiveVoiceProvider(entity: LiveVoiceProviderEntity) = put(entity)

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        providersById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        ids.forEach { id ->
            if (providersById[id]?.deleted == true) providersById.remove(id)
        }
        publish()
    }

    override suspend fun claimPending() {
        providersById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<LiveVoiceProviderEntity> =
        if (providersById.isEmpty()) {
            claimedForSyncResult
        } else {
            providersById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            providersById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeWebSearchSourceDao : WebSearchSourceDao {
    var claimedForSyncResult: List<WebSearchSourceEntity> = emptyList()

    /** Message-to-chat linkage for the `getByChatIdFlow` join. */
    val chatIdsByMessageId = mutableMapOf<MessageId, ChatId>()

    val sourcesById = LinkedHashMap<String, WebSearchSourceEntity>()
    private val sourcesFlow = MutableStateFlow<List<WebSearchSourceEntity>>(emptyList())

    private fun publish() {
        sourcesFlow.value = sourcesById.values.toList()
    }

    private fun put(entity: WebSearchSourceEntity) {
        sourcesById[entity.id] = entity
        publish()
    }

    override suspend fun insertAll(sources: List<WebSearchSourceEntity>) {
        sources.forEach(::put)
    }

    override suspend fun upsert(entity: WebSearchSourceEntity) = put(entity)

    override suspend fun getById(id: String): WebSearchSourceEntity? = sourcesById[id]?.takeUnless { it.deleted }

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        sourcesById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        ids.forEach { id ->
            if (sourcesById[id]?.deleted == true) sourcesById.remove(id)
        }
        publish()
    }

    override suspend fun getByMessageId(messageId: MessageId): List<WebSearchSourceEntity> =
        sourcesById.values.filter { it.messageId == messageId && !it.deleted }

    override fun getByChatIdFlow(chatId: ChatId): Flow<List<WebSearchSourceEntity>> =
        sourcesFlow.map { sources ->
            sources.filter { !it.deleted && chatIdsByMessageId[it.messageId] == chatId }
        }

    override suspend fun markExtracted(
        url: String,
        timestamp: Long,
    ) {
        sourcesById.values
            .filter { it.url == url }
            .forEach { put(it.copy(extracted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun claimPending() {
        sourcesById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<WebSearchSourceEntity> =
        if (sourcesById.isEmpty()) {
            claimedForSyncResult
        } else {
            sourcesById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            sourcesById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeMediaProviderDao : MediaProviderDao {
    var observeAllResult: Flow<List<MediaProviderEntity>> = flowOf(emptyList())
    val upsertCalls = mutableListOf<MediaProviderEntity>()
    var claimedForSyncResult: List<MediaProviderEntity> = emptyList()

    val providersById = LinkedHashMap<String, MediaProviderEntity>()
    private val providersFlow = MutableStateFlow<List<MediaProviderEntity>>(emptyList())

    private fun publish() {
        providersFlow.value = providersById.values.toList()
    }

    private fun put(entity: MediaProviderEntity) {
        providersById[entity.id] = entity
        publish()
    }

    override suspend fun getMediaProvider(id: String): MediaProviderEntity? = providersById[id]?.takeUnless { it.deleted }

    override suspend fun existsByIdIncludingDeleted(id: String): Boolean = providersById.containsKey(id)

    override fun observeAllMediaProviders(): Flow<List<MediaProviderEntity>> =
        if (providersById.isEmpty()) {
            observeAllResult
        } else {
            providersFlow.map { providers ->
                providers
                    .filter { !it.deleted }
                    .sortedByDescending { it.updatedAt }
            }
        }

    override suspend fun upsert(entity: MediaProviderEntity) {
        upsertCalls += entity
        put(entity)
    }

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        providersById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        ids.forEach { id ->
            if (providersById[id]?.deleted == true) providersById.remove(id)
        }
        publish()
    }

    override suspend fun claimPending() {
        providersById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<MediaProviderEntity> =
        if (providersById.isEmpty()) {
            claimedForSyncResult
        } else {
            providersById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            providersById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}
