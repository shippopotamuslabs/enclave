package com.browntowndev.enclave.core.infrastructure.data.security

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.application.port.inference.BYOK_CAC_BACKUP_PROVIDER_ID
import com.browntowndev.enclave.application.port.inference.CacBackupCredential
import com.browntowndev.enclave.core.testing.FakeByokVaultPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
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
    private lateinit var vaultPort: FakeByokVaultPort
    private lateinit var testScope: CoroutineScope
    private lateinit var dataStore: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>

    private val passwordPresentKey =
        booleanPreferencesKey(SettingsPreferenceKeys.CAC_MCP_PASSWORD_PRESENT)
    private val vaultClearedKey =
        booleanPreferencesKey(SettingsPreferenceKeys.CAC_MCP_PASSWORD_VAULT_CLEARED)
    private val vaultIdKey =
        stringPreferencesKey(SettingsPreferenceKeys.CAC_MCP_PASSWORD_VAULT_CREDENTIAL_ID)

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
        vaultPort = FakeByokVaultPort()
        port = CacCredentialPortImpl(apiKeyManager, dataStore, vaultPort, FakeLoggingPort())
    }

    @AfterEach
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun `save and retrieve round-trips the CAC password trimmed and enrolls the vault backup`() =
        runTest {
            assertNull(port.getCacMcpPassword())

            port.saveCacMcpPassword("  cac-secret  ")

            assertEquals("cac-secret", port.getCacMcpPassword())
            assertEquals(
                "cac-secret",
                apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS),
            )
            assertEquals(true, dataStore.data.first()[passwordPresentKey])
            assertEquals(
                listOf(Triple(BYOK_CAC_BACKUP_PROVIDER_ID, "CAC MCP password", "cac-secret")),
                vaultPort.enrollByServerIdCalls,
            )
            assertEquals("cred-server-1", dataStore.data.first()[vaultIdKey])
        }

    @Test
    fun `ENC-1100 save does not queue api_keys sync`() =
        runTest {
            port.saveCacMcpPassword("cac-secret")
            apiKeyManager.claimPending()

            assertTrue(apiKeyManager.getClaimedSyncAliases().isEmpty())
            assertFalse(apiKeyManager.getClaimedDeleteAliases().contains(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
        }

    @Test
    fun `vault backup failure does not fail the local save`() =
        runTest {
            vaultPort.enrollFailure = RuntimeException("vault down")

            port.saveCacMcpPassword("cac-secret")

            assertEquals("cac-secret", apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertEquals(true, dataStore.data.first()[passwordPresentKey])
            assertEquals(false, dataStore.data.first()[vaultClearedKey])
        }

    @Test
    fun `second save deletes the superseded vault backup`() =
        runTest {
            port.saveCacMcpPassword("cac-secret-one")
            vaultPort.enrolledByServerId = "cred-server-2"

            port.saveCacMcpPassword("cac-secret-two")

            assertEquals(listOf("cred-server-1"), vaultPort.deleteCalls)
            assertEquals("cred-server-2", dataStore.data.first()[vaultIdKey])
            assertEquals("cac-secret-two", port.getCacMcpPassword())
        }

    @Test
    fun `clear removes the password marks pending delete deletes the vault backup and clears flags`() =
        runTest {
            port.saveCacMcpPassword("cac-secret")
            apiKeyManager.claimPending()

            port.clearCacMcpPassword()
            apiKeyManager.claimPending()

            assertNull(apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertTrue(apiKeyManager.getClaimedDeleteAliases().contains(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertEquals(listOf("cred-server-1"), vaultPort.deleteCalls)
            assertEquals(false, dataStore.data.first()[passwordPresentKey])
            assertEquals(true, dataStore.data.first()[vaultClearedKey])
            assertNull(dataStore.data.first()[vaultIdKey])
        }

    @Test
    fun `vault delete failure does not fail clear`() =
        runTest {
            port.saveCacMcpPassword("cac-secret")
            vaultPort.deleteFailure = RuntimeException("vault down")

            port.clearCacMcpPassword()

            assertNull(apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertEquals(true, dataStore.data.first()[vaultClearedKey])
        }

    @Test
    fun `blank save clears the stored password and deletes the vault backup`() =
        runTest {
            port.saveCacMcpPassword("cac-secret")

            port.saveCacMcpPassword("   ")

            assertNull(apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertEquals(false, dataStore.data.first()[passwordPresentKey])
            assertEquals(listOf("cred-server-1"), vaultPort.deleteCalls)
        }

    @Test
    fun `ENC-1100 restore fetches the vault backup once into the local store`() =
        runTest {
            vaultPort.cacBackup = CacBackupCredential(id = "cred-restored", password = "cac-secret")

            assertEquals("cac-secret", port.getCacMcpPassword())

            assertEquals("cac-secret", apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertEquals(true, dataStore.data.first()[passwordPresentKey])
            assertEquals("cred-restored", dataStore.data.first()[vaultIdKey])
            assertEquals(1, vaultPort.fetchCacBackupCallCount)

            // Local hit from here on: no per-session vault fetch.
            assertEquals("cac-secret", port.getCacMcpPassword())
            assertEquals(1, vaultPort.fetchCacBackupCallCount)
        }

    @Test
    fun `ENC-1100 restore with no server backup returns null and fetches once per process`() =
        runTest {
            assertNull(port.getCacMcpPassword())
            assertNull(port.getCacMcpPassword())

            assertEquals(1, vaultPort.fetchCacBackupCallCount)
            assertEquals(0, vaultPort.enrollByServerIdCalls.size)
        }

    @Test
    fun `ENC-1100 failed restore consumes nothing and the next read retries`() =
        runTest {
            vaultPort.fetchCacBackupFailure = RuntimeException("offline")
            assertNull(port.getCacMcpPassword())
            assertEquals(1, vaultPort.fetchCacBackupCallCount)

            vaultPort.fetchCacBackupFailure = null
            vaultPort.cacBackup = CacBackupCredential(id = "cred-restored", password = "cac-secret")

            assertEquals("cac-secret", port.getCacMcpPassword())
            assertEquals(2, vaultPort.fetchCacBackupCallCount)
        }

    @Test
    fun `ENC-1100 clear suppresses restore in this and later processes over the same store`() =
        runTest {
            vaultPort.cacBackup = CacBackupCredential(id = "cred-server-1", password = "cac-secret")
            port.saveCacMcpPassword("cac-secret")
            port.clearCacMcpPassword()

            assertNull(port.getCacMcpPassword())
            assertEquals(0, vaultPort.fetchCacBackupCallCount)

            val laterProcess =
                CacCredentialPortImpl(apiKeyManager, dataStore, vaultPort, FakeLoggingPort())
            assertNull(laterProcess.getCacMcpPassword())
            assertEquals(0, vaultPort.fetchCacBackupCallCount)
        }
}
