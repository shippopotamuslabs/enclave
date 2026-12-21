package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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
