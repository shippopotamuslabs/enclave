package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.sqlite.db.SimpleSQLiteQuery
import com.browntowndev.enclave.core.infrastructure.data.local.CleanupDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MemoryEmbeddingMatch
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepair
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepairApplier
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import com.browntowndev.enclave.domain.model.memory.MemoryRetrievalPolicy
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.repository.MemoriesPort
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapLatest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MemoriesRepositoryImpl
    @Inject
    constructor(
        private val syncTrigger: CloudSyncTrigger,
        private val memoriesDao: MemoriesDao,
        private val embeddingDao: EmbeddingDao,
        private val embeddingEngine: EmbeddingEnginePort,
        private val healer: SensitivePersistenceSelfHealer,
        private val readRepairApplier: SensitiveRoomReadRepairApplier,
        private val cleanupDao: CleanupDao,
        private val transactionProvider: TransactionProviderPort,
    ) : MemoriesPort {
        private fun triggerSync() = syncTrigger.trigger()

        override fun getAllMemoriesFlow(): Flow<List<Memory>> =
            memoriesDao.getAllMemoriesFlow().mapLatest { entities ->
                val repairs = mutableListOf<SensitiveRoomReadRepair>()
                val out = entities.map { toDomain(it, repairs) }
                readRepairApplier.apply(repairs)
                out
            }

        override suspend fun getCoreMemories(): List<Memory> {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out =
                memoriesDao
                    .getMemoriesByCategories(
                        listOf(
                            MemoryCategory.CORE_IDENTITY,
                            MemoryCategory.PREFERENCES,
                            MemoryCategory.PSYCH_PROFILE,
                        ),
                    ).map { toDomain(it, repairs) }
            readRepairApplier.apply(repairs)
            return out
        }

        override suspend fun insertMemory(
            category: MemoryCategory,
            content: String,
        ): Memory {
            val entity =
                SensitiveEntityFieldEncryptors.encrypt(
                    MemoriesEntity(category = category, content = content, pendingSync = 1),
                    healer,
                )
            memoriesDao.insertMemory(entity)
            updateEmbedding(entity.id, content)
            triggerSync()
            return toDomain(entity, null)
        }

        override suspend fun updateMemory(
            id: String,
            content: String,
            category: MemoryCategory?,
        ) {
            val existing = memoriesDao.getMemoryById(id) ?: return
            val updated =
                SensitiveEntityFieldEncryptors.encrypt(
                    existing.copy(
                        content = content,
                        category = category ?: existing.category,
                        updatedAt = System.currentTimeMillis(),
                        pendingSync = 1,
                    ),
                    healer,
                )
            memoriesDao.updateMemory(updated)
            updateEmbedding(updated.id, content)
            triggerSync()
        }

        override suspend fun getMemoryById(id: String): Memory? {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out = memoriesDao.getMemoryById(id)?.let { toDomain(it, repairs) }
            readRepairApplier.apply(repairs)
            return out
        }

        override suspend fun deleteMemory(id: String) {
            memoriesDao.softDeleteById(id)
            deleteEmbedding(id)
            triggerSync()
        }

        override suspend fun deleteAllMemories() {
            val purgeCutoffMillis = System.currentTimeMillis()
            transactionProvider.runInTransaction {
                cleanupDao.deleteMemories()
                cleanupDao.deleteMemoryEmbeddings(SimpleSQLiteQuery("DELETE FROM memory_embeddings"))
            }
            syncTrigger.triggerCloudMemoriesPurge(purgeCutoffMillis)
        }

        private suspend fun updateEmbedding(
            id: String,
            content: String,
        ) {
            val vector = embeddingEngine.getEmbedding(content)
            val vectorString = vector.joinToString(",", prefix = "[", postfix = "]")
            val query = SimpleSQLiteQuery("INSERT OR REPLACE INTO memory_embeddings(id, vector) VALUES ('$id', '$vectorString')")
            embeddingDao.insertEmbedding(query)
        }

        private suspend fun deleteEmbedding(id: String) {
            val query = SimpleSQLiteQuery("DELETE FROM memory_embeddings WHERE id = '$id'")
            embeddingDao.insertEmbedding(query) // Re-using insert method for general execution
        }

        override suspend fun searchMemories(
            queryVector: FloatArray,
            limit: Int,
            maxDistance: Float?,
            excludeCategories: Set<MemoryCategory>,
        ): List<Memory> {
            val candidatePool =
                if (excludeCategories.isEmpty() && maxDistance == null) {
                    limit
                } else {
                    maxOf(limit, MemoryRetrievalPolicy.SEARCH_CANDIDATE_POOL)
                }
            val vectorString = queryVector.joinToString(",", prefix = "[", postfix = "]")
            val sql =
                """
                SELECT id, distance
                FROM memory_embeddings
                WHERE vector MATCH '$vectorString' AND k = $candidatePool
                ORDER BY distance
                """.trimIndent()

            val matches = embeddingDao.searchMemoryEmbeddingMatches(SimpleSQLiteQuery(sql))
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val results =
                buildList {
                    for (match in matches) {
                        if (size >= limit) break
                        resolveRelevantMemory(match, maxDistance, excludeCategories, repairs)?.let(::add)
                    }
                }

            readRepairApplier.apply(repairs)
            return results
        }

        private suspend fun resolveRelevantMemory(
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

        private fun toDomain(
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
