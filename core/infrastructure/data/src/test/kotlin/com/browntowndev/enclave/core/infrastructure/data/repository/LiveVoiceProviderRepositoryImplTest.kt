package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.FakeEnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.FakeSharedPreferences
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

@Tag("slow")
class LiveVoiceProviderRepositoryImplTest {
    private lateinit var database: FakeEnclaveDatabase
    private lateinit var liveVoiceProviderDao: LiveVoiceProviderDao
    private lateinit var apiKeyManager: ApiKeyManager
    private lateinit var repository: LiveVoiceProviderRepositoryImpl

    @BeforeEach
    fun setUp() {
        database = FakeEnclaveDatabase()
        liveVoiceProviderDao = database.liveVoiceProviderDao()
        val prefs = FakeSharedPreferences()
        apiKeyManager =
            ApiKeyManager(
                { prefs },
                InMemoryPreferencesDataStore(),
                CoroutineScope(SupervisorJob() + Dispatchers.Default),
            )
        repository =
            LiveVoiceProviderRepositoryImpl(
                RecordingCloudSyncTrigger(),
                liveVoiceProviderDao,
                apiKeyManager,
                testSensitiveSelfHealer(FakeLocalDataEncryptionService()),
                database.realReadRepairApplier(),
            )
    }

    @Test
    @DisplayName("LV-REPO-001")
    fun lvRepo001_getLiveVoiceProvidersMapsEntityToDomain() =
        runTest {
            val entities =
                listOf(
                    LiveVoiceProviderEntity(
                        id = "1",
                        displayName = "OpenAI RT",
                        provider = ApiProvider.OPENAI,
                        voiceName = "alloy",
                        modelName = null,
                        baseUrl = "https://api.openai.com",
                        credentialAlias = "alias-1",
                    ),
                )
            entities.forEach { liveVoiceProviderDao.upsertLiveVoiceProvider(it) }

            val result = repository.getLiveVoiceProviders().first()

            assertEquals(1, result.size)
            assertEquals("1", result[0].id.value)
            assertEquals("OpenAI RT", result[0].displayName)
            assertEquals(ApiProvider.OPENAI, result[0].provider)
            assertEquals("alloy", result[0].voiceName)
            assertEquals("https://api.openai.com", result[0].baseUrl)
        }

    @Test
    @DisplayName("LV-REPO-002")
    fun lvRepo002_saveInsertsEntityAndStoresApiKey() =
        runTest {
            val asset =
                LiveVoiceProviderAsset(
                    id = LiveVoiceProviderId("1"),
                    displayName = "xAI RT",
                    provider = ApiProvider.XAI,
                    voiceName = "eve",
                    modelName = null,
                    baseUrl = "https://api.x.ai/v1",
                    credentialAlias = "alias-x",
                )

            val resultId = repository.saveLiveVoiceProvider(asset, "sk-test")

            assertEquals("1", resultId.value)
            assertEquals("alias-x", liveVoiceProviderDao.getLiveVoiceProvider("1")?.credentialAlias)
            assertEquals("sk-test", apiKeyManager.get("alias-x"))
        }

    @Test
    @DisplayName("LV-REPO-003")
    fun lvRepo003_saveDefaultsBlankCredentialAliasToLvId() =
        runTest {
            val asset =
                LiveVoiceProviderAsset(
                    id = LiveVoiceProviderId("abc"),
                    displayName = "xAI RT",
                    provider = ApiProvider.XAI,
                    voiceName = "eve",
                    modelName = null,
                    baseUrl = null,
                    credentialAlias = "  ",
                )

            repository.saveLiveVoiceProvider(asset, "k")

            assertEquals("lv-abc", liveVoiceProviderDao.getLiveVoiceProvider("abc")?.credentialAlias)
            assertEquals("k", apiKeyManager.get("lv-abc"))
        }
}
