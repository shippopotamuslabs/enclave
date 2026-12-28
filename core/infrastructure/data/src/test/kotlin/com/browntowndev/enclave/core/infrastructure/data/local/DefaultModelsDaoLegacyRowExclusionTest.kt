package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.useWriterConnection
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.util.UUID

@ExtendWith(InMemoryEnclaveDatabaseExtension::class)
class DefaultModelsDaoLegacyRowExclusionTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var database: EnclaveDatabase
    private lateinit var dao: DefaultModelsDao

    @BeforeEach
    fun setup() {
        database = currentInMemoryEnclaveDatabase()
        dao = database.defaultModelsDao()
    }

    @Test
    @DisplayName("ENC-1274: legacy fast/thinking rows never surface as MAIN in list or sync-claim queries")
    fun legacyRowsAreExcludedFromListsAndSyncClaim() =
        runTest {
            // DefaultModelEntity requires exactly one config id, so every raw
            // row points at this real local configuration (FK + init check).
            val modelId = LocalModelId(UUID.randomUUID().toString())
            val configId = LocalModelConfigurationId("legacy-test-config")
            database.localModelsDao().upsert(
                LocalModelEntity(
                    id = modelId,
                    modelFileFormat = ModelFileFormat.GGUF,
                    huggingFaceModelName = "q",
                    remoteFilename = "q",
                    localFilename = "q",
                    sha256 = "q",
                    sizeInBytes = 1,
                    isMultimodal = false,
                ),
            )
            database.localModelConfigurationsDao().upsert(
                LocalModelConfigurationEntity(id = configId, localModelId = modelId, displayName = "c"),
            )
            insertLegacyRow(modelType = "fast", localConfigId = configId.value, deleted = 1, pendingSync = 1)
            insertLegacyRow(modelType = "thinking", localConfigId = configId.value, deleted = 0, pendingSync = 1)
            insertLegacyRow(modelType = "default", localConfigId = configId.value, deleted = 0, pendingSync = 1)

            assertEquals(listOf(ModelType.DEFAULT), dao.getAll().map { it.modelType })
            assertEquals(listOf(ModelType.DEFAULT), dao.observeAll().first().map { it.modelType })
            assertEquals(
                listOf(ModelType.DEFAULT),
                dao.observeAllWithDetails().first().map { it.modelType },
            )

            dao.claimPending()

            assertEquals(listOf(ModelType.DEFAULT), dao.getClaimedForSync().map { it.modelType })
        }

    private suspend fun insertLegacyRow(
        modelType: String,
        localConfigId: String,
        deleted: Int,
        pendingSync: Int,
    ) {
        database.useWriterConnection { connection ->
            connection.usePrepared(
                """
                INSERT INTO default_models (
                    model_type, local_config_id, api_config_id, tts_provider_id,
                    media_provider_id, live_voice_provider_id, source, provided_model_id,
                    updated_at, pending_sync, deleted
                ) VALUES (
                    '$modelType', '$localConfigId', NULL, NULL, NULL, NULL, NULL, NULL,
                    1, $pendingSync, $deleted
                )
                """.trimIndent(),
            ) { statement ->
                statement.step()
            }
        }
    }
}
