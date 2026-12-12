package com.browntowndev.enclave.core.infrastructure.data.security

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.browntowndev.enclave.application.port.security.CacCredentialPort
import com.browntowndev.enclave.domain.model.settings.SettingsPreferenceKeys
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CacCredentialPortImpl
    @Inject
    constructor(
        private val apiKeyManager: ApiKeyManager,
        private val dataStore: DataStore<Preferences>,
    ) : CacCredentialPort {
        override suspend fun getCacMcpPassword(): String? = apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS)

        override suspend fun saveCacMcpPassword(password: String) {
            val normalizedPassword = password.trim()
            apiKeyManager.save(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS, normalizedPassword)
            dataStore.edit { preferences ->
                preferences[CAC_MCP_PASSWORD_PRESENT_KEY] = normalizedPassword.isNotBlank()
            }
        }

        override suspend fun clearCacMcpPassword() {
            apiKeyManager.delete(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS)
            dataStore.edit { preferences ->
                preferences[CAC_MCP_PASSWORD_PRESENT_KEY] = false
            }
        }

        private companion object {
            val CAC_MCP_PASSWORD_PRESENT_KEY =
                booleanPreferencesKey(SettingsPreferenceKeys.CAC_MCP_PASSWORD_PRESENT)
        }
    }
