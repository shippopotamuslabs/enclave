package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.data.repository.createFrameworkInMemoryEnclaveDatabase
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.util.UUID

/**
 * ENC-460 keeper: split from [LocalModelConfigurationsDaoTest]. The
 * duplicate-name upsert relies on Room's `@Upsert` conflict fallback
 * (insert fails UNIQUE, adapter falls back to a no-op update), which
 * decides from the exception message — null on plain JVM under the
 * bundled driver. Stays on Robolectric with the framework driver until
 * Room fixes `EntityUpsertAdapter` for driver exceptions.
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class LocalModelConfigurationsDuplicateNameTest {
    private lateinit var database: EnclaveDatabase
    private lateinit var modelsDao: LocalModelsDao
    private lateinit var configDao: LocalModelConfigurationsDao

    @BeforeEach
    fun setup() {
        database =
            createFrameworkInMemoryEnclaveDatabase(
                ApplicationProvider.getApplicationContext(),
            )
        modelsDao = database.localModelsDao()
        configDao = database.localModelConfigurationsDao()
    }

    @AfterEach
    fun tearDown() {
        database.close()
    }

    private fun nextModelId() = LocalModelId(UUID.randomUUID().toString())

    @Test
    fun `duplicate display name per local model asset is rejected via upsert replace`() =
        runTest {
            val modelId = nextModelId()
            modelsDao.upsert(
                LocalModelEntity(
                    id = modelId,
                    modelFileFormat = ModelFileFormat.GGUF,
                    huggingFaceModelName = "qwen",
                    remoteFilename = "qwen.gguf",
                    localFilename = "qwen.gguf",
                    sha256 = "abc",
                    sizeInBytes = 100,
                ),
            )

            configDao.upsert(
                LocalModelConfigurationEntity(
                    id = LocalModelConfigurationId("test-config-1"),
                    localModelId = modelId,
                    displayName = "Creative",
                ),
            )
            configDao.upsert(
                LocalModelConfigurationEntity(
                    id = LocalModelConfigurationId("test-config-2"),
                    localModelId = modelId,
                    displayName = "Creative",
                ),
            )

            val allConfigs = configDao.getAllForAsset(modelId)
            assertEquals(1, allConfigs.size)
        }
}
