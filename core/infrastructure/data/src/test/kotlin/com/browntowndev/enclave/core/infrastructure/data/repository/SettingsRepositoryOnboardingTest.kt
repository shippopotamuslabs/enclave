package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.robolectric.junit.jupiter.RobolectricExtension
import java.nio.file.Path

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class SettingsRepositoryOnboardingTest {
    @TempDir
    lateinit var tempDir: Path

    // -------- OB-12 --------

    @Test
    @DisplayName("OB-12 — updateAgeConfirmed(true) persists true to settings flow")
    fun `OB-12 updateAgeConfirmed true is read back as true from settingsFlow`() =
        runTest {
            val repository = createRepository(backgroundScope)

            // Precondition: default is false
            assertFalse(repository.settingsFlow.first().ageConfirmed)

            repository.updateAgeConfirmed(true)

            assertTrue(
                repository.settingsFlow.first().ageConfirmed,
                "settingsFlow.first().ageConfirmed should be true after updateAgeConfirmed(true)",
            )
        }

    // -------- OB-13 --------

    @Test
    @DisplayName("OB-13 — updateOnboardingCompleted(true) round-trips correctly")
    fun `OB-13 updateOnboardingCompleted true is read back as true from settingsFlow`() =
        runTest {
            val repository = createRepository(backgroundScope)

            // Precondition: default is false
            assertFalse(
                repository.settingsFlow.first().onboardingCompleted,
                "onboardingCompleted should default to false",
            )

            repository.updateOnboardingCompleted(true)

            assertTrue(
                repository.settingsFlow.first().onboardingCompleted,
                "settingsFlow.first().onboardingCompleted should be true after updateOnboardingCompleted(true)",
            )
        }

    @Test
    @DisplayName("ENC-507 — account presence choice round-trips through settingsFlow")
    fun `ENC-507 updateAccountPresenceChoice is read back from settingsFlow`() =
        runTest {
            val repository = createRepository(backgroundScope)

            assertNull(repository.settingsFlow.first().accountPresenceChoice)

            repository.updateAccountPresenceChoice(AccountPresenceChoice.NoAccount)
            assertEquals(
                AccountPresenceChoice.NoAccount,
                repository.settingsFlow.first().accountPresenceChoice,
            )

            repository.updateAccountPresenceChoice(AccountPresenceChoice.SignedIn)
            assertEquals(
                AccountPresenceChoice.SignedIn,
                repository.settingsFlow.first().accountPresenceChoice,
            )
        }

    @Test
    @DisplayName("ENC-507 — unknown stored account presence name reads as null")
    fun `ENC-507 unknown stored choice name reads as null`() =
        runTest {
            val dataStore =
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { tempDir.resolve("settings-presence-unknown.preferences_pb").toFile() },
                )
            dataStore.edit { preferences ->
                preferences[stringPreferencesKey("settings_account_presence_choice")] = "BOGUS"
            }
            val context = ApplicationProvider.getApplicationContext<Context>()
            val apiKeyManager = testApiKeyManager(context, backgroundScope, "settings_presence_unknown_prefs")
            val repository =
                SettingsRepositoryImpl(
                    dataStore = dataStore,
                    apiKeyManager = apiKeyManager,
                    localEncryption = LocalDataEncryptionService.NoOp,
                )

            assertNull(repository.settingsFlow.first().accountPresenceChoice)
        }

    // -------- helpers --------

    private fun createRepository(scope: CoroutineScope): SettingsRepositoryImpl {
        val dataStore =
            PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { tempDir.resolve("settings-${System.nanoTime()}.preferences_pb").toFile() },
            )
        // Real ApiKeyManager over cleared Robolectric prefs: has() is false for every alias.
        val context = ApplicationProvider.getApplicationContext<Context>()
        val apiKeyManager = testApiKeyManager(context, scope, "settings_onboarding_test_prefs")
        return SettingsRepositoryImpl(
            dataStore = dataStore,
            apiKeyManager = apiKeyManager,
            localEncryption = LocalDataEncryptionService.NoOp,
        )
    }
}
