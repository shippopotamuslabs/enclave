package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.FakeCleanupDao
import com.browntowndev.enclave.core.infrastructure.data.FakeEnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesEntity
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTransactionProvider
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test


/**
 * Translated from MockK to hand-written fakes (ENC-28): recording DAO fakes
 * capture the entities the repository writes, and the recording sync
 * trigger counts its calls. Incidental cleanup DAO / read-repair applier
 * are the real implementations over the map-backed fakes in
 * `FakeEnclaveDatabase` (ENC-452).
 */
@Tag("slow")
class MemoriesRepositorySyncTest {
    private lateinit var syncTrigger: RecordingCloudSyncTrigger
    private val memoriesDao = FakeMemoriesDao()
    private val embeddingDao = FakeEmbeddingDao()
    private val embeddingEngine = FakeEmbeddingEngine()

    private lateinit var repository: MemoriesRepositoryImpl

    @BeforeEach
    fun setup() {
        syncTrigger = RecordingCloudSyncTrigger()
        embeddingEngine.uniformEmbedding = floatArrayOf(0.1f)

        repository =
            MemoriesRepositoryImpl(
                syncTrigger = syncTrigger,
                memoriesDao = memoriesDao,
                embeddingDao = embeddingDao,
                embeddingEngine = embeddingEngine,
                healer = testSensitiveSelfHealer(FakeLocalDataEncryptionService(), FakeLoggingPort()),
                readRepairApplier = FakeEnclaveDatabase().realReadRepairApplier(),
                cleanupDao = FakeCleanupDao(),
                transactionProvider = FakeTransactionProvider(),
            )
    }

    @Test
    fun `insertMemory sets pendingSync to 1 and triggers sync`() =
        runTest {
            repository.insertMemory(MemoryCategory.CORE_IDENTITY, "I am a test")

            assertEquals(1, memoriesDao.insertCalls.single().pendingSync)
            assertEquals(1, syncTrigger.triggerCalls)
        }

    @Test
    fun `updateMemory sets pendingSync to 1 and triggers sync`() =
        runTest {
            val entity = MemoriesEntity(id = "id", category = MemoryCategory.CORE_IDENTITY, content = "old")
            memoriesDao.entities[entity.id] = entity

            repository.updateMemory("id", "new content", null)

            assertEquals(1, memoriesDao.updateCalls.single().pendingSync)
            assertEquals(1, syncTrigger.triggerCalls)
        }

    @Test
    fun `deleteMemory triggers sync`() =
        runTest {
            repository.deleteMemory("id")

            assertEquals(listOf("id"), memoriesDao.softDeleteCalls.map { it.first })
            assertEquals(1, syncTrigger.triggerCalls)
        }
}
