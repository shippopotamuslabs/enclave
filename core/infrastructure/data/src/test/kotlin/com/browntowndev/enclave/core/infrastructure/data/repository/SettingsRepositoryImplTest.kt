package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.testing.FakeCacCredentialPort
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.robolectric.junit.jupiter.RobolectricExtension
import java.nio.charset.StandardCharsets
import java.nio.file.Path

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class SettingsRepositoryImplTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `settingsFlow defaults background inference enabled when preference is absent`() =
        runTest {
            val repository = createRepository(backgroundScope)

            val settings = repository.settingsFlow.first()

            assertTrue(settings.backgroundInferenceEnabled)
        }

    @Test
    fun `transcription settings default local raw`() =
        runTest {
            val repository = createRepository(backgroundScope)

            val settings = repository.settingsFlow.first()

            assertEquals(TranscriptionMode.LOCAL, settings.transcriptionMode)
            assertEquals(DictationStyle.RAW, settings.dictationStyle)
        }

    @Test
    fun `updateTranscriptionMode and updateDictationStyle persist`() =
        runTest {
            val repository = createRepository(backgroundScope)

            repository.updateTranscriptionMode(TranscriptionMode.CLOUD)
            repository.updateDictationStyle(DictationStyle.POLISHED)

            val settings = repository.settingsFlow.first()
            assertEquals(TranscriptionMode.CLOUD, settings.transcriptionMode)
            assertEquals(DictationStyle.POLISHED, settings.dictationStyle)
        }

    @Test
    fun `updateBackgroundInferenceEnabled persists explicit false`() =
        runTest {
            val repository = createRepository(backgroundScope)

            repository.updateBackgroundInferenceEnabled(false)

            assertFalse(repository.settingsFlow.first().backgroundInferenceEnabled)
        }

    @Test
    fun `updateCustomPromptText stores encrypted value and emits plaintext`() =
        runTest {
            val dataStore = createDataStore(backgroundScope)
            val fakeEnc = FakeLocalDataEncryptionService()
            val repository = createRepository(dataStore = dataStore, localEncryption = fakeEnc, scope = backgroundScope)

            repository.updateCustomPromptText("answer like me")

            assertEquals("PCENC:v1:aes-gcm:answer like me", dataStore.data.first()[customPromptTextKey])
            assertEquals("answer like me", repository.settingsFlow.first().customPromptText)
            assertEquals(
                "SettingsRepositoryImpl|settings_custom_prompt_text|singleton",
                fakeEnc.lastEncryptAad?.toString(StandardCharsets.UTF_8),
            )
        }

    @Test
    fun `settingsFlow self-heals plaintext custom prompt text`() =
        runTest {
            val dataStore = createDataStore(backgroundScope)
            dataStore.edit { preferences ->
                preferences[customPromptTextKey] = "plaintext prompt"
            }
            val repository =
                createRepository(
                    dataStore = dataStore,
                    localEncryption = FakeLocalDataEncryptionService(),
                    scope = backgroundScope,
                )

            assertEquals("plaintext prompt", repository.settingsFlow.first().customPromptText)

            assertEquals("PCENC:v1:aes-gcm:plaintext prompt", dataStore.data.first()[customPromptTextKey])
        }

    @Test
    fun `settingsFlow defaults CAC config empty and password absent on a fresh store`() =
        runTest {
            val repository = createRepository(backgroundScope)

            val settings = repository.settingsFlow.first()

            assertEquals(CacConfig(), settings.cacConfig)
            assertFalse(settings.cacPasswordPresent)
        }

    @Test
    fun `saveCacConfig persists trimmed config and clearCacConfig removes it`() =
        runTest {
            val repository = createRepository(backgroundScope)

            repository.saveCacConfig(
                CacConfig(
                    defaultEnvironment = " stratum ",
                    defaultProject = " cac-live-test ",
                    idleStopThresholdMinutes = 45,
                ),
            )

            assertEquals(
                CacConfig(
                    defaultEnvironment = "stratum",
                    defaultProject = "cac-live-test",
                    idleStopThresholdMinutes = 45,
                ),
                repository.settingsFlow.first().cacConfig,
            )

            repository.clearCacConfig()

            assertEquals(CacConfig(), repository.settingsFlow.first().cacConfig)
        }

    @Test
    fun `legacy stored daemon url is ignored and cleared on read`() =
        runTest {
            val dataStore = createDataStore(backgroundScope)
            dataStore.edit { preferences ->
                preferences[stringPreferencesKey("settings_cac_daemon_url")] = "https://daemon.example.com"
                preferences[stringPreferencesKey("settings_cac_default_environment")] = "stratum"
            }
            val repository = createRepository(dataStore = dataStore, scope = backgroundScope)

            val settings = repository.settingsFlow.first()

            assertEquals("stratum", settings.cacConfig.defaultEnvironment)
            assertFalse(dataStore.data.first().contains(stringPreferencesKey("settings_cac_daemon_url")))
        }

    @Test
    fun `cacPasswordPresent falls back to the credential store when the flag preference is absent`() =
        runTest {
            val scope = backgroundScope
            val dataStore = createDataStore(scope)
            val context = ApplicationProvider.getApplicationContext<Context>()
            val apiKeyManager = testApiKeyManager(context, scope, "settings_impl_cac_test_prefs")
            val repository =
                SettingsRepositoryImpl(
                    dataStore = dataStore,
                    apiKeyManager = apiKeyManager,
                )

            assertFalse(repository.settingsFlow.first().cacPasswordPresent)

            apiKeyManager.save(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS, "cac-secret")

            assertTrue(repository.settingsFlow.first().cacPasswordPresent)
        }

    @Test
    fun `cacPasswordPresent delegates to the credential port when the local copy is absent`() =
        runTest {
            val scope = backgroundScope
            val dataStore = createDataStore(scope)
            val context = ApplicationProvider.getApplicationContext<Context>()
            val apiKeyManager = testApiKeyManager(context, scope, "settings_impl_cac_port_prefs")
            val cacPort =
                FakeCacCredentialPort().apply { saveCacMcpPassword("cac-secret") }
            val repository =
                SettingsRepositoryImpl(
                    dataStore = dataStore,
                    apiKeyManager = apiKeyManager,
                    cacCredentialPort = cacPort,
                )

            assertTrue(repository.settingsFlow.first().cacPasswordPresent)
            assertTrue(cacPort.getCallCount >= 1)
            assertNull(apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))

            val callsAfterAbsentRead = cacPort.getCallCount
            apiKeyManager.save(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS, "local-secret")

            assertTrue(repository.settingsFlow.first().cacPasswordPresent)
            assertEquals(callsAfterAbsentRead, cacPort.getCallCount)
        }

    // ENC-568: enrolled search presence comes from the single vault-marker
    // derivation over the credential store; a legacy device-key value in a
    // search alias does not read as present.
    @Test
    fun `search presence derives from the vault marker in the credential store`() =
        runTest {
            val scope = backgroundScope
            val dataStore = createDataStore(scope)
            val context = ApplicationProvider.getApplicationContext<Context>()
            val apiKeyManager = testApiKeyManager(context, scope, "settings_impl_search_presence_prefs")
            val repository =
                SettingsRepositoryImpl(
                    dataStore = dataStore,
                    apiKeyManager = apiKeyManager,
                )

            val initial = repository.settingsFlow.first()
            assertFalse(initial.tavilyKeyPresent)
            assertNull(initial.tavilyVaultCredentialId)

            apiKeyManager.save(
                ApiKeyManager.TAVILY_SEARCH_ALIAS,
                ByokVaultCredentialMarker.aliasFor("cred-tavily-9"),
            )
            apiKeyManager.save(ApiKeyManager.EXA_SEARCH_ALIAS, "legacy-exa-key")

            val settings = repository.settingsFlow.first()
            assertTrue(settings.tavilyKeyPresent)
            assertEquals("cred-tavily-9", settings.tavilyVaultCredentialId)
            assertFalse(settings.exaKeyPresent)
            assertNull(settings.exaVaultCredentialId)
            assertFalse(settings.xApiKeyPresent)
            assertNull(settings.xVaultCredentialId)
        }

    @Test
    fun `save and clear search keys write no DataStore presence boolean`() =
        runTest {
            val scope = backgroundScope
            val dataStore = createDataStore(scope)
            val context = ApplicationProvider.getApplicationContext<Context>()
            val apiKeyManager = testApiKeyManager(context, scope, "settings_impl_search_write_prefs")
            val repository =
                SettingsRepositoryImpl(
                    dataStore = dataStore,
                    apiKeyManager = apiKeyManager,
                )

            repository.saveTavilyApiKey(ByokVaultCredentialMarker.aliasFor("cred-tavily-9"))
            repository.saveExaApiKey(ByokVaultCredentialMarker.aliasFor("cred-exa-9"))
            repository.saveXApiKey(ByokVaultCredentialMarker.aliasFor("cred-x-9"))

            val saved = repository.settingsFlow.first()
            assertTrue(saved.tavilyKeyPresent)
            assertTrue(saved.exaKeyPresent)
            assertTrue(saved.xApiKeyPresent)

            val preferences = dataStore.data.first()
            assertFalse(preferences.contains(booleanPreferencesKey("settings_tavily_key_present")))
            assertFalse(preferences.contains(booleanPreferencesKey("settings_exa_key_present")))
            assertFalse(preferences.contains(booleanPreferencesKey("settings_x_api_key_present")))

            repository.clearTavilyApiKey()
            repository.clearExaApiKey()
            repository.clearXApiKey()

            val cleared = repository.settingsFlow.first()
            assertFalse(cleared.tavilyKeyPresent)
            assertFalse(cleared.exaKeyPresent)
            assertFalse(cleared.xApiKeyPresent)
        }

    // ENC-568 (PR #830 MUST-FIX): an already-subscribed collector must see
    // presence change when save/clear write only the credential store. The
    // test ApiKeyManager marks pending sync into its own separate
    // in-memory DataStore, so no edit to the settings DataStore can rescue
    // a stale flow; the repository revision bump is the only trigger.
    @Test
    fun `subscribed collector sees search presence change on save and clear`() =
        runTest {
            val scope = backgroundScope
            val dataStore = createDataStore(scope)
            val context = ApplicationProvider.getApplicationContext<Context>()
            val apiKeyManager = testApiKeyManager(context, scope, "settings_impl_search_subscription_prefs")
            val repository =
                SettingsRepositoryImpl(
                    dataStore = dataStore,
                    apiKeyManager = apiKeyManager,
                )

            val emissions = async { repository.settingsFlow.take(3).toList() }
            testScheduler.advanceUntilIdle()

            repository.saveTavilyApiKey(ByokVaultCredentialMarker.aliasFor("cred-tavily-9"))
            testScheduler.advanceUntilIdle()

            repository.clearTavilyApiKey()
            val list = emissions.await()

            assertEquals(3, list.size)
            assertFalse(list[0].tavilyKeyPresent)
            assertTrue(list[1].tavilyKeyPresent)
            assertEquals("cred-tavily-9", list[1].tavilyVaultCredentialId)
            assertFalse(list[2].tavilyKeyPresent)
            assertNull(list[2].tavilyVaultCredentialId)
        }

    private fun createRepository(scope: CoroutineScope): SettingsRepositoryImpl {
        val dataStore = createDataStore(scope)
        return createRepository(dataStore = dataStore, scope = scope)
    }

    private fun createDataStore(scope: CoroutineScope) =
        PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { tempDir.resolve("settings-${System.nanoTime()}.preferences_pb").toFile() },
        )

    private fun createRepository(
        dataStore: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>,
        localEncryption: LocalDataEncryptionService = LocalDataEncryptionService.NoOp,
        scope: CoroutineScope,
    ): SettingsRepositoryImpl {
        // Real ApiKeyManager over cleared Robolectric prefs: has() is false for every alias.
        val context = ApplicationProvider.getApplicationContext<Context>()
        val apiKeyManager = testApiKeyManager(context, scope, "settings_impl_test_prefs")
        return SettingsRepositoryImpl(
            dataStore = dataStore,
            apiKeyManager = apiKeyManager,
            localEncryption = localEncryption,
        )
    }

    private companion object {
        private val customPromptTextKey = stringPreferencesKey("settings_custom_prompt_text")
    }
}
