package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.ArtifactBlockEmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MemoryEmbeddingMatch
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakeArtifactBlockEmbeddingDao : ArtifactBlockEmbeddingDao {
    val deleteBlockEmbeddingQueries = mutableListOf<androidx.sqlite.db.SupportSQLiteQuery>()
    val insertBlockEmbeddingQueries = mutableListOf<androidx.sqlite.db.SupportSQLiteQuery>()
    val searchSimilarBlocksQueries = mutableListOf<androidx.sqlite.db.SupportSQLiteQuery>()
    var searchSimilarBlocksResult: List<String> = emptyList()

    override suspend fun deleteBlockEmbedding(query: androidx.sqlite.db.SupportSQLiteQuery): Int {
        deleteBlockEmbeddingQueries += query
        return 0
    }

    override suspend fun insertBlockEmbedding(query: androidx.sqlite.db.SupportSQLiteQuery): Long {
        insertBlockEmbeddingQueries += query
        return 0L
    }

    override suspend fun searchSimilarBlocks(query: androidx.sqlite.db.SupportSQLiteQuery): List<String> {
        searchSimilarBlocksQueries += query
        return searchSimilarBlocksResult
    }
}

class FakeEmbeddingDao : EmbeddingDao {
    val embeddingsByMessageId = LinkedHashMap<String, EmbeddingEntity>()

    override suspend fun searchSimilarMessages(query: androidx.sqlite.db.SupportSQLiteQuery): List<String> = emptyList()

    override suspend fun searchMemoryEmbeddingMatches(query: androidx.sqlite.db.SupportSQLiteQuery): List<MemoryEmbeddingMatch> =
        emptyList()

    override suspend fun insertEmbedding(query: androidx.sqlite.db.SupportSQLiteQuery): Long = 0L

    override suspend fun getEmbeddingMetadata(messageId: String): EmbeddingEntity? = embeddingsByMessageId[messageId]

    override suspend fun insertEmbeddingMetadata(entity: EmbeddingEntity) {
        embeddingsByMessageId[entity.messageId] = entity
    }

    override suspend fun deleteEmbeddingMetadata(messageId: String) {
        embeddingsByMessageId.remove(messageId)
    }
}

class FakeMemoriesDao : MemoriesDao {
    var claimedForSyncResult: List<MemoriesEntity> = emptyList()

    val memoriesById = LinkedHashMap<String, MemoriesEntity>()
    private val memoriesFlow = MutableStateFlow<List<MemoriesEntity>>(emptyList())

    private fun publish() {
        memoriesFlow.value = memoriesById.values.toList()
    }

    private fun put(memory: MemoriesEntity) {
        memoriesById[memory.id] = memory
        publish()
    }

    override suspend fun insertMemory(memory: MemoriesEntity) = put(memory)

    override suspend fun updateMemory(memory: MemoriesEntity) {
        if (memoriesById.containsKey(memory.id)) put(memory)
    }

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        memoriesById[id]?.let { put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        ids.forEach { id ->
            if (memoriesById[id]?.deleted == true) memoriesById.remove(id)
        }
        publish()
    }

    override suspend fun getMemoryById(id: String): MemoriesEntity? = memoriesById[id]?.takeUnless { it.deleted }

    override suspend fun getMemoriesByCategories(categories: List<MemoryCategory>): List<MemoriesEntity> =
        memoriesById.values.filter { !it.deleted && it.category in categories }

    override fun getAllMemoriesFlow(): Flow<List<MemoriesEntity>> =
        memoriesFlow.map { memories ->
            memories.filter { !it.deleted }.sortedByDescending { it.updatedAt }
        }

    override suspend fun searchMemoriesRaw(query: androidx.sqlite.db.SupportSQLiteQuery): List<MemoriesEntity> = emptyList()

    override suspend fun claimPending() {
        memoriesById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<MemoriesEntity> =
        if (memoriesById.isEmpty()) {
            claimedForSyncResult
        } else {
            memoriesById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            memoriesById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }

    override suspend fun getAllIds(): List<String> = memoriesById.values.filter { !it.deleted }.map { it.id }
}
