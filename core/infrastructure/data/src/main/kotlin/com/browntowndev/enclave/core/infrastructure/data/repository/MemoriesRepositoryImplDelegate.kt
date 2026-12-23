package com.browntowndev.enclave.core.infrastructure.data.repository
import androidx.sqlite.db.SimpleSQLiteQuery
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MemoryEmbeddingMatch
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepair
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort

internal class MemoriesRepositoryImplDelegate(
    private val syncTrigger: CloudSyncTrigger,
    private val memoriesDao: MemoriesDao,
    private val embeddingDao: EmbeddingDao,
    private val embeddingEngine: EmbeddingEnginePort,
    private val healer: SensitivePersistenceSelfHealer,
) {
    fun triggerSync() = syncTrigger.trigger()

    suspend fun updateEmbedding(
        id: String,
        content: String,
    ) {
        val vector = embeddingEngine.getEmbedding(content)
        val vectorString = vector.joinToString(",", prefix = "[", postfix = "]")
        val query = SimpleSQLiteQuery("INSERT OR REPLACE INTO memory_embeddings(id, vector) VALUES ('$id', '$vectorString')")
        embeddingDao.insertEmbedding(query)
    }

    suspend fun deleteEmbedding(id: String) {
        val query = SimpleSQLiteQuery("DELETE FROM memory_embeddings WHERE id = '$id'")
        embeddingDao.insertEmbedding(query) // Re-using insert method for general execution
    }

    suspend fun resolveRelevantMemory(
        match: MemoryEmbeddingMatch,
        maxDistance: Float?,
        excludeCategories: Set<MemoryCategory>,
        repairs: MutableList<SensitiveRoomReadRepair>,
    ): Memory? {
        if (maxDistance != null && match.distance > maxDistance) return null

        val entity = memoriesDao.getMemoryById(match.id) ?: return null
        if (entity.deleted || entity.category in excludeCategories) return null

        return toDomain(entity, repairs)
    }

    fun toDomain(
        entity: MemoriesEntity,
        readRepairs: MutableList<SensitiveRoomReadRepair>?,
    ): Memory {
        val decrypted = SensitiveEntityFieldEncryptors.decrypt(entity, healer, readRepairs)
        return Memory(
            id = decrypted.id,
            category = decrypted.category,
            content = decrypted.content,
            createdAt = decrypted.createdAt,
            updatedAt = decrypted.updatedAt,
        )
    }
}
