package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.sqlite.db.SimpleSQLiteQuery
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.repository.MemoriesPort
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import com.browntowndev.enclave.core.infrastructure.data.local.CleanupDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesEntity
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepair
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepairApplier
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import com.browntowndev.enclave.domain.model.memory.MemoryRetrievalPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapLatest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MemoriesRepositoryImpl
    // ENC-943 (LongParameterList, 8 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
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
        private val delegate =
            MemoriesRepositoryImplDelegate(
                syncTrigger = syncTrigger,
                memoriesDao = memoriesDao,
                embeddingDao = embeddingDao,
                embeddingEngine = embeddingEngine,
                healer = healer,
            )

        override fun getAllMemoriesFlow(): Flow<List<Memory>> =
            memoriesDao.getAllMemoriesFlow().mapLatest { entities ->
                val repairs = mutableListOf<SensitiveRoomReadRepair>()
                val out = entities.map { delegate.toDomain(it, repairs) }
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
                    ).map { delegate.toDomain(it, repairs) }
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
            delegate.updateEmbedding(entity.id, content)
            delegate.triggerSync()
            return delegate.toDomain(entity, null)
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
            delegate.updateEmbedding(updated.id, content)
            delegate.triggerSync()
        }

        override suspend fun getMemoryById(id: String): Memory? {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out = memoriesDao.getMemoryById(id)?.let { delegate.toDomain(it, repairs) }
            readRepairApplier.apply(repairs)
            return out
        }

        override suspend fun deleteMemory(id: String) {
            memoriesDao.softDeleteById(id)
            delegate.deleteEmbedding(id)
            delegate.triggerSync()
        }

        override suspend fun deleteAllMemories() {
            val purgeCutoffMillis = System.currentTimeMillis()
            transactionProvider.runInTransaction {
                cleanupDao.deleteMemories()
                cleanupDao.deleteMemoryEmbeddings(SimpleSQLiteQuery("DELETE FROM memory_embeddings"))
            }
            syncTrigger.triggerCloudMemoriesPurge(purgeCutoffMillis)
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
                        delegate.resolveRelevantMemory(match, maxDistance, excludeCategories, repairs)?.let(::add)
                    }
                }

            readRepairApplier.apply(repairs)
            return results
        }
    }
