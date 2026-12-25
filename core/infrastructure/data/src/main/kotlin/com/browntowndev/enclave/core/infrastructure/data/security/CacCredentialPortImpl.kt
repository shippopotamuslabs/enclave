package com.browntowndev.enclave.core.infrastructure.data.security

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.application.port.inference.BYOK_CAC_BACKUP_PROVIDER_ID
import com.browntowndev.enclave.application.port.inference.ByokVaultPort
import com.browntowndev.enclave.application.port.security.CacCredentialPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.settings.SettingsPreferenceKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local CAC password owner (ENC-1100): the device-local copy used at
 * connect time. Save also enrolls the server-side backup copy in the
 * BYOK vault (kind `cac`); a backup failure never fails the local
 * save. Clear removes the local copy and deletes the vault backup
 * when its credential id is known locally. The first read with no
 * local copy performs the one-time vault restore into the local
 * store, unless the user cleared the credential on this device
 * (persisted suppression); a failed restore consumes nothing, so a
 * later read may retry. The password is never logged.
 */
@Singleton
class CacCredentialPortImpl
    @Inject
    constructor(
        private val apiKeyManager: ApiKeyManager,
        private val dataStore: DataStore<Preferences>,
        private val byokVaultPort: ByokVaultPort,
        private val loggingPort: LoggingPort,
    ) : CacCredentialPort {
        private val restoreAttempted = AtomicBoolean(false)

        override suspend fun getCacMcpPassword(): String? = localPassword() ?: restoreFromVaultBackup()

        override suspend fun saveCacMcpPassword(password: String) {
            val normalizedPassword = password.trim()
            if (normalizedPassword.isBlank()) {
                clearCacMcpPassword()
                return
            }
            apiKeyManager.save(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS, normalizedPassword)
            dataStore.edit { preferences ->
                preferences[CAC_MCP_PASSWORD_PRESENT_KEY] = true
                preferences[CAC_MCP_PASSWORD_VAULT_CLEARED_KEY] = false
            }
            backupToVault(normalizedPassword)
        }

        override suspend fun clearCacMcpPassword() {
            val vaultCredentialId = dataStore.data.first()[CAC_MCP_PASSWORD_VAULT_ID_KEY]
            apiKeyManager.delete(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS)
            dataStore.edit { preferences ->
                preferences[CAC_MCP_PASSWORD_PRESENT_KEY] = false
                preferences[CAC_MCP_PASSWORD_VAULT_CLEARED_KEY] = true
                preferences.remove(CAC_MCP_PASSWORD_VAULT_ID_KEY)
            }
            if (!vaultCredentialId.isNullOrBlank()) {
                deleteVaultCopy(vaultCredentialId)
            }
        }

        private fun localPassword(): String? =
            apiKeyManager
                .get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS)
                ?.trim()
                ?.takeIf { it.isNotBlank() }

        private suspend fun restoreFromVaultBackup(): String? =
            if (
                dataStore.data.first()[CAC_MCP_PASSWORD_VAULT_CLEARED_KEY] == true ||
                !restoreAttempted.compareAndSet(false, true)
            ) {
                null
            } else {
                fetchAndStoreBackup()
            }

        private suspend fun fetchAndStoreBackup(): String? =
            try {
                byokVaultPort.fetchCacBackup()?.let { backup ->
                    backup.password
                        .trim()
                        .takeIf { it.isNotBlank() }
                        ?.also { password -> storeRestoredBackup(backup.id, password) }
                }
            } catch (error: CancellationException) {
                restoreAttempted.set(false)
                throw error
            } catch (error: Exception) {
                // A failed fetch (offline, signed out, server error)
                // consumes nothing: the next read retries the restore.
                restoreAttempted.set(false)
                loggingPort.warning(TAG, "CAC password vault restore failed", error)
                null
            }

        private suspend fun storeRestoredBackup(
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

        private suspend fun backupToVault(password: String) {
            val previousCredentialId = dataStore.data.first()[CAC_MCP_PASSWORD_VAULT_ID_KEY]
            val newCredentialId =
                try {
                    byokVaultPort.enrollWithServerProviderId(
                        BYOK_CAC_BACKUP_PROVIDER_ID,
                        CAC_BACKUP_LABEL,
                        password,
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    loggingPort.warning(TAG, "CAC password vault backup failed", error)
                    return
                }
            dataStore.edit { preferences ->
                preferences[CAC_MCP_PASSWORD_VAULT_ID_KEY] = newCredentialId
            }
            // Keep exactly one server copy: drop the superseded backup.
            if (!previousCredentialId.isNullOrBlank() && previousCredentialId != newCredentialId) {
                deleteVaultCopy(previousCredentialId)
            }
        }

        private suspend fun deleteVaultCopy(vaultCredentialId: String) {
            try {
                byokVaultPort.delete(vaultCredentialId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                loggingPort.warning(TAG, "CAC password vault backup delete failed", error)
            }
        }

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
