package com.browntowndev.enclave.core.infrastructure.data.security

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.domain.model.settings.SettingsPreferenceKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.File

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class CacCredentialPortImplTest {
    private lateinit var apiKeyManager: ApiKeyManager
    private lateinit var port: CacCredentialPortImpl
    private lateinit var testScope: CoroutineScope
    private lateinit var dataStore: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>

    private val passwordPresentKey =
        booleanPreferencesKey(SettingsPreferenceKeys.CAC_MCP_PASSWORD_PRESENT)

    @BeforeEach
    fun setup() {
        testScope = CoroutineScope(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("cac_credential_test_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        dataStore =
            PreferenceDataStoreFactory.create(
                scope = testScope,
                produceFile = { File(context.cacheDir, "cac_credential_test_${System.nanoTime()}.preferences_pb") },
            )
        apiKeyManager = ApiKeyManager({ prefs }, dataStore, testScope) { "user-a" }
        port = CacCredentialPortImpl(apiKeyManager, dataStore)
    }

    @AfterEach
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun `save and retrieve round-trips the CAC password trimmed`() =
        runTest {
            assertNull(port.getCacMcpPassword())

            port.saveCacMcpPassword("  cac-secret  ")

            assertEquals("cac-secret", port.getCacMcpPassword())
            assertEquals(
                "cac-secret",
                apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS),
            )
        }

    @Test
    fun `save marks the CAC alias pending sync and sets the present flag`() =
        runTest {
            port.saveCacMcpPassword("cac-secret")
            apiKeyManager.claimPending()

            assertTrue(apiKeyManager.getClaimedSyncAliases().contains(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertFalse(apiKeyManager.getClaimedDeleteAliases().contains(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertEquals(true, dataStore.data.first()[passwordPresentKey])
        }

    @Test
    fun `clear removes the password marks pending delete and clears the present flag`() =
        runTest {
            port.saveCacMcpPassword("cac-secret")
            apiKeyManager.claimPending()

            port.clearCacMcpPassword()
            apiKeyManager.claimPending()

            assertNull(port.getCacMcpPassword())
            assertTrue(apiKeyManager.getClaimedDeleteAliases().contains(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertEquals(false, dataStore.data.first()[passwordPresentKey])
        }

    @Test
    fun `blank save clears the stored password`() =
        runTest {
            port.saveCacMcpPassword("cac-secret")

            port.saveCacMcpPassword("   ")

            assertNull(port.getCacMcpPassword())
            assertEquals(false, dataStore.data.first()[passwordPresentKey])
        }
}
