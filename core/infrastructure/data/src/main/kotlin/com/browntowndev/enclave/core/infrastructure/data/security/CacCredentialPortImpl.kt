package com.browntowndev.enclave.core.infrastructure.data.security

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.application.port.inference.BYOK_CAC_BACKUP_PROVIDER_ID
import com.browntowndev.enclave.application.port.inference.ByokVaultPort
import com.browntowndev.enclave.application.port.security.CacCredentialPort
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.settings.SettingsPreferenceKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** CAC password owner: local copy, vault backup, restore, and wipe. */
// ENC-943: cohesive port surface; delegates would scatter it.
// ENC-1433: implements CacCredentialPort in full; the function count mirrors that port surface while delegates own the internal logic.
@Suppress("TooManyFunctions")
@Singleton
class CacCredentialPortImpl
    @Inject
    constructor(
        private val apiKeyManager: ApiKeyManager,
        private val dataStore: DataStore<Preferences>,
        private val byokVaultPort: ByokVaultPort,
    ) : CacCredentialPort {
        private val mutex = Mutex()
        private val restoreAttempted = AtomicBoolean(false)

        override suspend fun getCacMcpPassword(): String? = mutex.withLock { getLocked() }

        override suspend fun saveCacMcpPassword(password: String) {
            mutex.withLock { saveLocked(password) }
        }

        override suspend fun clearCacMcpPassword() {
            mutex.withLock { clearLocked() }
        }

        override suspend fun wipeCacMcpPassword() {
            mutex.withLock { wipeLocked() }
        }

        private suspend fun getLocked(): String? {
            localPassword()?.let { return it }
            if (dataStore.data.first()[CAC_MCP_PASSWORD_VAULT_CLEARED_KEY] == true) {
                return null
            }
            if (!restoreAttempted.compareAndSet(false, true)) {
                return localPassword()
            }
            return guardedVaultCall(
                "CAC password vault restore failed",
                onFailure = {
                    restoreAttempted.set(false)
                    null
                },
            ) {
                fetchAndStoreBackupLocked()
            }
        }

        private suspend fun fetchAndStoreBackupLocked(): String? {
            val backup = byokVaultPort.fetchCacBackup() ?: return null
            val password = backup.password.trim().takeIf { it.isNotBlank() } ?: return null
            // Direct store writes bypass this port; re-check before storing.
            localPassword()?.let { return it }
            if (dataStore.data.first()[CAC_MCP_PASSWORD_VAULT_CLEARED_KEY] == true) {
                return null
            }
            storeRestoredBackupLocked(backup.id, password)
            return password
        }

        private suspend fun storeRestoredBackupLocked(
            vaultCredentialId: String,
            password: String,
        ) {
            apiKeyManager.save(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS, password)
            dataStore.edit { preferences ->
                preferences[CAC_MCP_PASSWORD_PRESENT_KEY] = true
                if (vaultCredentialId.isNotBlank()) {
                    preferences[CAC_MCP_PASSWORD_VAULT_ID_KEY] = vaultCredentialId
                }
            }
        }

        private suspend fun saveLocked(password: String) {
            val normalizedPassword = password.trim()
            if (normalizedPassword.isBlank()) {
                clearLocked()
                return
            }
            apiKeyManager.save(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS, normalizedPassword)
            dataStore.edit { preferences ->
                preferences[CAC_MCP_PASSWORD_PRESENT_KEY] = true
                preferences[CAC_MCP_PASSWORD_VAULT_CLEARED_KEY] = false
            }
            backupToVaultLocked(normalizedPassword)
        }

        private suspend fun clearLocked() {
            apiKeyManager.delete(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS)
            dataStore.edit { preferences ->
                preferences[CAC_MCP_PASSWORD_PRESENT_KEY] = false
                preferences[CAC_MCP_PASSWORD_VAULT_CLEARED_KEY] = true
            }
            removeVaultIdIfDeletedLocked()
        }

        private suspend fun wipeLocked() {
            apiKeyManager.deleteFromRemote(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS)
            dataStore.edit { preferences ->
                preferences[CAC_MCP_PASSWORD_PRESENT_KEY] = false
                preferences[CAC_MCP_PASSWORD_VAULT_CLEARED_KEY] = true
            }
            removeVaultIdIfDeletedLocked()
        }

        // Keep the known id until the server delete succeeds so a later clear retries it;
        // an offline failure can still leave a copy a fresh device would restore.
        private suspend fun removeVaultIdIfDeletedLocked() {
            if (deleteAllCacBackupsLocked(exceptCredentialId = null)) {
                dataStore.edit { preferences -> preferences.remove(CAC_MCP_PASSWORD_VAULT_ID_KEY) }
            }
        }

        private suspend fun backupToVaultLocked(password: String) {
            val previouslyStoredVaultId =
                dataStore.data.first()[CAC_MCP_PASSWORD_VAULT_ID_KEY]
            val newCredentialId =
                guardedVaultCall(
                    "CAC password vault backup failed",
                    onFailure = { null },
                ) {
                    byokVaultPort.enrollWithServerProviderId(
                        BYOK_CAC_BACKUP_PROVIDER_ID,
                        CAC_BACKUP_LABEL,
                        password,
                    )
                } ?: return
            val idStored =
                guardedVaultCall(
                    "CAC password vault backup id store failed",
                    onFailure = { false },
                ) {
                    dataStore.edit { preferences ->
                        preferences[CAC_MCP_PASSWORD_VAULT_ID_KEY] = newCredentialId
                    }
                    true
                }
            if (!idStored) {
                // Server dedupe can return the credential already stored
                // on this device; deleting it would remove the live backup.
                if (newCredentialId != previouslyStoredVaultId) {
                    deleteVaultCopyLocked(newCredentialId)
                }
                return
            }
            // Exactly one server copy: drop every other `cac` row.
            deleteAllCacBackupsLocked(exceptCredentialId = newCredentialId)
        }

        private suspend fun deleteAllCacBackupsLocked(exceptCredentialId: String?): Boolean =
            guardedVaultCall(
                "CAC password vault backup delete failed",
                onFailure = { false },
            ) {
                byokVaultPort.deleteAllCacBackups(exceptCredentialId)
                true
            }

        private suspend fun deleteVaultCopyLocked(vaultCredentialId: String) {
            guardedVaultCall(
                "CAC password vault backup delete failed",
                onFailure = {},
            ) {
                byokVaultPort.delete(vaultCredentialId)
            }
        }

        private suspend fun <T> guardedVaultCall(
            logMessage: String,
            onFailure: () -> T,
            call: suspend () -> T,
        ): T =
            try {
                call()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DebugLog.w(TAG, logMessage, error)
                onFailure()
            }

        private fun localPassword(): String? =
            apiKeyManager
                .get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS)
                ?.trim()
                ?.takeIf { it.isNotBlank() }

        private companion object {
            const val TAG = "CacCredential"
            const val CAC_BACKUP_LABEL = "CAC MCP password"
            val CAC_MCP_PASSWORD_PRESENT_KEY =
                booleanPreferencesKey(SettingsPreferenceKeys.CAC_MCP_PASSWORD_PRESENT)
            val CAC_MCP_PASSWORD_VAULT_CLEARED_KEY =
                booleanPreferencesKey(SettingsPreferenceKeys.CAC_MCP_PASSWORD_VAULT_CLEARED)
            val CAC_MCP_PASSWORD_VAULT_ID_KEY =
                stringPreferencesKey(SettingsPreferenceKeys.CAC_MCP_PASSWORD_VAULT_CREDENTIAL_ID)
        }
    }
