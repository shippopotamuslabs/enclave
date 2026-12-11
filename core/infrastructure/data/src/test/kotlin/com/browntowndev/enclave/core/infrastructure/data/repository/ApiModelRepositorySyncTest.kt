package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.FakeApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.FakeEnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

@Tag("slow")
class ApiModelRepositorySyncTest {
    private lateinit var database: FakeEnclaveDatabase
    private lateinit var syncTrigger: RecordingCloudSyncTrigger
    private lateinit var apiCredentialsDao: ApiCredentialsDao
    private lateinit var apiModelConfigurationsDao: ApiModelConfigurationsDao
    private val apiKeyManager = FakeApiKeyManager()
    private val cryptoManager = FakeCryptoManagerPort()

    private lateinit var repository: ApiModelRepositoryImpl

    @BeforeEach
    fun setup() {
        database = FakeEnclaveDatabase()
        syncTrigger = RecordingCloudSyncTrigger()
        apiCredentialsDao = database.apiCredentialsDao()
        apiModelConfigurationsDao = database.apiModelConfigurationsDao()
        repository =
            ApiModelRepositoryImpl(
                syncTrigger = syncTrigger,
                apiCredentialsDao = apiCredentialsDao,
                apiModelConfigurationsDao = apiModelConfigurationsDao,
                apiKeyManager = apiKeyManager,
                cryptoManager = cryptoManager,
                healer = testSensitiveSelfHealer(FakeLocalDataEncryptionService()),
                readRepairApplier = database.realReadRepairApplier(),
            )
    }

    @Test
    fun `saveCredentials sets pendingSync to 1 and triggers sync`() =
        runTest {
            val credentials =
                ApiCredentials(
                    id = ApiCredentialsId(""),
                    displayName = "Test",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "alias",
                )

            cryptoManager.hasCachedKeyValue = true
            cryptoManager.cachedDekValue = ByteArray(32) { 0x5A }
            cryptoManager.encryptResult = Result.success(byteArrayOf(1, 2, 3))

            val savedId = repository.saveCredentials(credentials, "key", null)

            val stored = apiCredentialsDao.getById(savedId)
            assertEquals(1, stored?.pendingSync)
            assertEquals(1, syncTrigger.triggerCalls)
        }

    @Test
    fun `saveConfiguration sets pendingSync to 1 and triggers sync`() =
        runTest {
            // Parent credentials row required by the configuration table's foreign key.
            apiCredentialsDao.insert(
                ApiCredentialsEntity(
                    id = ApiCredentialsId("cred-id"),
                    displayName = "Creds",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "cred-alias",
                ),
            )
            val config =
                ApiModelConfiguration(
                    id = ApiModelConfigurationId(""),
                    apiCredentialsId = ApiCredentialsId("cred-id"),
                    modelId = "gpt-4o",
                    displayName = "Config",
                )

            val savedId = repository.saveConfiguration(config)

            val stored = apiModelConfigurationsDao.getById(savedId)
            assertEquals(1, stored?.pendingSync)
            assertEquals(1, syncTrigger.triggerCalls)
        }

    @Test
    fun `deleteCredentials triggers sync`() =
        runTest {
            apiCredentialsDao.insert(
                ApiCredentialsEntity(
                    id = ApiCredentialsId("id"),
                    displayName = "Test",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "alias",
                ),
            )

            repository.deleteCredentials(ApiCredentialsId("id"))

            assertEquals(1, syncTrigger.triggerCalls)
            assertNull(apiCredentialsDao.getById(ApiCredentialsId("id")))
        }
}
