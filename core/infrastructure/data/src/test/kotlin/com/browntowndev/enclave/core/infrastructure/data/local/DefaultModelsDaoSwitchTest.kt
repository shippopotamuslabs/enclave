package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.data.repository.createFrameworkInMemoryEnclaveDatabase
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.util.UUID

/**
 * ENC-460 keeper: split from [DefaultModelsDaoTest]. The second `@Upsert`
 * relies on Room's conflict fallback, which matches exception messages for
 * `SQLITE_CONSTRAINT_*` tokens the bundled driver never emits — so this
 * stays on Robolectric with the framework driver until Room fixes
 * `EntityUpsertAdapter` for driver exceptions.
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class DefaultModelsDaoSwitchTest {
    private lateinit var database: EnclaveDatabase
    private lateinit var dao: DefaultModelsDao

    @BeforeEach
    fun setup() {
        database =
            createFrameworkInMemoryEnclaveDatabase(
                ApplicationProvider.getApplicationContext(),
            )
        dao = database.defaultModelsDao()
    }

    @AfterEach
    fun tearDown() {
        database.close()
    }

    private fun nextModelId() = LocalModelId(UUID.randomUUID().toString())

    private fun nextCredId() = ApiCredentialsId(UUID.randomUUID().toString())

    @Test
    fun `switch default from local to API`() =
        runTest {
            val modelId = nextModelId()
            val localId = LocalModelConfigurationId("test-local-config-1")
            val apiId = ApiModelConfigurationId("test-api-config-1")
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
                LocalModelConfigurationEntity(
                    id = localId,
                    localModelId = modelId,
                    displayName = "c",
                ),
            )
            val credId = nextCredId()
            database.apiCredentialsDao().upsert(
                ApiCredentialsEntity(
                    id = credId,
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "key",
                    displayName = "gpt",
                ),
            )
            database.apiModelConfigurationsDao().upsert(
                ApiModelConfigurationEntity(
                    id = apiId,
                    apiCredentialsId = credId,
                    modelId = "",
                    displayName = "def",
                ),
            )

            dao.upsert(DefaultModelEntity(modelType = ModelType.MAIN, localConfigId = localId, apiConfigId = null))
            dao.upsert(DefaultModelEntity(modelType = ModelType.MAIN, localConfigId = null, apiConfigId = apiId))

            val retrieved = dao.getDefault(ModelType.MAIN)
            assertEquals(apiId, retrieved?.apiConfigId)
            assertNull(retrieved?.localConfigId)
        }
}
