package com.browntowndev.enclave.core.infrastructure.data.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.application.port.inference.BYOK_CAC_BACKUP_PROVIDER_ID
import com.browntowndev.enclave.application.port.inference.ByokVaultPort
import com.browntowndev.enclave.application.port.inference.CacBackupCredential
import com.browntowndev.enclave.core.testing.FakeByokVaultPort
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.OpenAiApiMode
import com.browntowndev.enclave.domain.model.inference.ApiProvider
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
import java.io.IOException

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
        port = CacCredentialPortImpl(apiKeyManager, dataStore, vaultPort)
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
            assertEquals(listOf("cred-server-1"), vaultPort.deleteAllCacCalls)
        }

    @Test
    fun `save does not queue api_keys sync`() =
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

            assertEquals(listOf("cred-server-1", "cred-server-2"), vaultPort.deleteAllCacCalls)
            assertEquals(emptyList<String>(), vaultPort.deleteCalls)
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
            assertEquals(listOf("cred-server-1", null), vaultPort.deleteAllCacCalls)
            assertEquals(emptyList<String>(), vaultPort.deleteCalls)
            assertEquals(false, dataStore.data.first()[passwordPresentKey])
            assertEquals(true, dataStore.data.first()[vaultClearedKey])
            assertNull(dataStore.data.first()[vaultIdKey])
        }

    @Test
    fun `vault delete failure does not fail clear and keeps the id for retry`() =
        runTest {
            port.saveCacMcpPassword("cac-secret")
            vaultPort.deleteAllCacFailure = RuntimeException("vault down")

            port.clearCacMcpPassword()

            assertNull(apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertEquals(true, dataStore.data.first()[vaultClearedKey])
            assertEquals("cred-server-1", dataStore.data.first()[vaultIdKey])

            vaultPort.deleteAllCacFailure = null
            port.clearCacMcpPassword()

            assertNull(dataStore.data.first()[vaultIdKey])
            assertEquals(listOf("cred-server-1", null, null), vaultPort.deleteAllCacCalls)
        }

    @Test
    fun `blank save clears the stored password and deletes the vault backup`() =
        runTest {
            port.saveCacMcpPassword("cac-secret")

            port.saveCacMcpPassword("   ")

            assertNull(apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertEquals(false, dataStore.data.first()[passwordPresentKey])
            assertEquals(listOf("cred-server-1", null), vaultPort.deleteAllCacCalls)
        }

    @Test
    fun `restore fetches the vault backup once into the local store`() =
        runTest {
            vaultPort.cacBackup = CacBackupCredential(id = "cred-restored", password = "cac-secret")

            assertEquals("cac-secret", port.getCacMcpPassword())

            assertEquals("cac-secret", apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertEquals(true, dataStore.data.first()[passwordPresentKey])
            assertEquals("cred-restored", dataStore.data.first()[vaultIdKey])
            assertEquals(1, vaultPort.fetchCacBackupCallCount)

            assertEquals("cac-secret", port.getCacMcpPassword())
            assertEquals(1, vaultPort.fetchCacBackupCallCount)
        }

    @Test
    fun `restore with no server backup returns null and fetches once per process`() =
        runTest {
            assertNull(port.getCacMcpPassword())
            assertNull(port.getCacMcpPassword())

            assertEquals(1, vaultPort.fetchCacBackupCallCount)
            assertEquals(0, vaultPort.enrollByServerIdCalls.size)
        }

    @Test
    fun `failed restore consumes nothing and the next read retries`() =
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
    fun `clear suppresses restore in this and later processes over the same store`() =
        runTest {
            vaultPort.cacBackup = CacBackupCredential(id = "cred-server-1", password = "cac-secret")
            port.saveCacMcpPassword("cac-secret")
            port.clearCacMcpPassword()

            assertNull(port.getCacMcpPassword())
            assertEquals(0, vaultPort.fetchCacBackupCallCount)

            val laterProcess =
                CacCredentialPortImpl(apiKeyManager, dataStore, vaultPort)
            assertNull(laterProcess.getCacMcpPassword())
            assertEquals(0, vaultPort.fetchCacBackupCallCount)
        }

    @Test
    fun `vault id store failure deletes the just-enrolled backup and keeps the local save`() =
        runTest {
            val failingStore = FailingVaultIdDataStore(dataStore)
            val failingPort =
                CacCredentialPortImpl(apiKeyManager, failingStore, vaultPort)
            failingStore.failVaultIdEdits = true

            failingPort.saveCacMcpPassword("cac-secret")

            assertEquals("cac-secret", apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertEquals(listOf("cred-server-1"), vaultPort.deleteCalls)
            assertNull(dataStore.data.first()[vaultIdKey])
        }

    @Test
    fun `vault id store failure for the already-stored id does not delete the live backup`() =
        runTest {
            // First save stores cred-server-1 as the vault id on this device.
            port.saveCacMcpPassword("cac-secret")
            vaultPort.deleteCalls.clear()
            vaultPort.deleteAllCacCalls.clear()

            val failingStore = FailingVaultIdDataStore(dataStore)
            // Arm the store failure only after enroll returns, so it lands
            // on the backup id store. The fake enroll returns the
            // already-stored id, as server dedupe does for an unchanged
            // password.
            val armingPort =
                ArmVaultIdStoreFailurePort(vaultPort) { failingStore.failVaultIdEdits = true }
            val failingPort =
                CacCredentialPortImpl(apiKeyManager, failingStore, armingPort)

            failingPort.saveCacMcpPassword("cac-secret")

            assertEquals("cac-secret", apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertFalse(vaultPort.deleteCalls.contains("cred-server-1"))
            // The failure path returns early: no success-path delete-all runs.
            assertTrue(vaultPort.deleteAllCacCalls.isEmpty())
            assertEquals("cred-server-1", dataStore.data.first()[vaultIdKey])
        }

    @Test
    fun `restore re-check returns a password stored directly during the fetch`() =
        runTest {
            vaultPort.cacBackup = CacBackupCredential(id = "cred-restored", password = "backup-secret")
            vaultPort.fetchCacBackupHook = {
                apiKeyManager.save(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS, "direct-secret")
            }

            assertEquals("direct-secret", port.getCacMcpPassword())
            assertEquals("direct-secret", apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
        }

    @Test
    fun `wipe clears local and vault state without queueing a sync delete`() =
        runTest {
            port.saveCacMcpPassword("cac-secret")

            port.wipeCacMcpPassword()
            apiKeyManager.claimPending()

            assertNull(apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertFalse(
                apiKeyManager.getClaimedDeleteAliases().contains(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS),
            )
            assertEquals(false, dataStore.data.first()[passwordPresentKey])
            assertEquals(true, dataStore.data.first()[vaultClearedKey])
            assertNull(dataStore.data.first()[vaultIdKey])
            assertTrue(vaultPort.deleteAllCacCalls.contains(null))
        }

    private class FailingVaultIdDataStore(
        private val inner: DataStore<Preferences>,
    ) : DataStore<Preferences> {
        var failVaultIdEdits: Boolean = false

        override val data: kotlinx.coroutines.flow.Flow<Preferences> = inner.data

        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            inner.updateData { preferences ->
                val result = transform(preferences)
                if (failVaultIdEdits && result[vaultIdKey] != null) {
                    throw IOException("disk full")
                }
                result
            }

        private companion object {
            val vaultIdKey =
                stringPreferencesKey(SettingsPreferenceKeys.CAC_MCP_PASSWORD_VAULT_CREDENTIAL_ID)
        }
    }

    /** Arms [afterEnroll] once enroll returns, to fail the next vault id store. */
    private class ArmVaultIdStoreFailurePort(
        private val delegate: FakeByokVaultPort,
        private val afterEnroll: () -> Unit,
    ) : ByokVaultPort {
        override suspend fun enroll(
            provider: ApiProvider,
            label: String,
            apiKey: String,
            supersedesCredentialId: String?,
            baseUrl: String?,
            openaiApiMode: OpenAiApiMode?,
        ): ByokVaultCredential =
            delegate.enroll(provider, label, apiKey, supersedesCredentialId, baseUrl, openaiApiMode)

        override suspend fun updateMetadata(
            vaultCredentialId: String,
            provider: ApiProvider,
            label: String?,
            baseUrl: String?,
            openaiApiMode: OpenAiApiMode?,
        ): ByokVaultCredential = delegate.updateMetadata(vaultCredentialId, provider, label, baseUrl, openaiApiMode)

        override suspend fun enrollWithServerProviderId(
            serverProviderId: String,
            label: String,
            apiKey: String,
            supersedesCredentialId: String?,
        ): String {
            val enrolledId =
                delegate.enrollWithServerProviderId(
                    serverProviderId,
                    label,
                    apiKey,
                    supersedesCredentialId,
                )
            afterEnroll()
            return enrolledId
        }

        override suspend fun delete(vaultCredentialId: String) = delegate.delete(vaultCredentialId)

        override suspend fun fetchCacBackup(): CacBackupCredential? = delegate.fetchCacBackup()

        override suspend fun deleteAllCacBackups(exceptCredentialId: String?) =
            delegate.deleteAllCacBackups(exceptCredentialId)
    }
}
