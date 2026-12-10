package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.FakeEnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelEntity
import com.browntowndev.enclave.core.testing.FakeTransactionProvider
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

@Tag("slow")
class LocalModelRepositorySyncTest {
    private lateinit var database: FakeEnclaveDatabase
    private lateinit var syncTrigger: RecordingCloudSyncTrigger
    private lateinit var configsDao: LocalModelConfigurationsDao
    private val transactionProvider = FakeTransactionProvider()

    private lateinit var repository: LocalModelRepositoryImpl

    @BeforeEach
    fun setup() {
        database = FakeEnclaveDatabase()
        syncTrigger = RecordingCloudSyncTrigger()
        configsDao = database.localModelConfigurationsDao()
        repository =
            LocalModelRepositoryImpl(
                syncTrigger = syncTrigger,
                modelsDao = database.localModelsDao(),
                configsDao = configsDao,
                defaultModelsDao = database.defaultModelsDao(),
                transactionProvider = transactionProvider,
                healer = testSensitiveSelfHealer(FakeLocalDataEncryptionService()),
                readRepairApplier = database.realReadRepairApplier(),
            )
    }

    /** Seeds the parent local-model row the configuration table's foreign key requires. */
    private suspend fun seedLocalModel() {
        database.localModelsDao().upsert(
            LocalModelEntity(
                id = LocalModelId("model-id"),
                modelFileFormat = ModelFileFormat.GGUF,
                huggingFaceModelName = "hf/model",
                remoteFilename = "model.gguf",
                localFilename = "model.gguf",
                sha256 = "abc",
                sizeInBytes = 1L,
            ),
        )
    }

    private fun config() =
        LocalModelConfiguration(
            id = LocalModelConfigurationId("id"),
            localModelId = LocalModelId("model-id"),
            displayName = "Config",
            maxTokens = 100,
            contextWindow = 100,
            temperature = 0.5,
            topP = 0.5,
            topK = 50,
            repetitionPenalty = 1.0,
            systemPrompt = "",
        )

    @Test
    fun `upsertLocalConfiguration sets pendingSync to 1 and triggers sync`() =
        runTest {
            seedLocalModel()

            repository.upsertLocalConfiguration(config())

            val stored = configsDao.getById(LocalModelConfigurationId("id"))
            assertEquals(1, stored?.pendingSync)
            assertEquals(1, syncTrigger.triggerCalls)
        }

    @Test
    fun `deleteConfiguration triggers sync`() =
        runTest {
            seedLocalModel()
            repository.upsertLocalConfiguration(config())

            repository.deleteConfiguration(LocalModelConfigurationId("id"))

            assertNull(configsDao.getById(LocalModelConfigurationId("id")))
            assertEquals(2, syncTrigger.triggerCalls)
        }
}
