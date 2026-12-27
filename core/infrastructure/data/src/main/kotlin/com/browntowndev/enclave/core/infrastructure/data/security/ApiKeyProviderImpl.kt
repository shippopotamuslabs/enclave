package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ApiKeyProviderImpl
    @Inject
    constructor(
        private val apiKeyManager: ApiKeyManager,
        private val apiCredentialsDao: ApiCredentialsDao,
        private val cryptoManager: CryptoManagerPort,
    ) : ApiKeyProviderPort {
        override suspend fun getApiKey(credentialAlias: String): String? {
            val normalizedAlias = credentialAlias.trim().takeIf { it.isNotEmpty() } ?: return null
            val cached = apiKeyManager.get(normalizedAlias)?.takeIf { it.isNotBlank() }
            val entity = apiCredentialsDao.getByCredentialAlias(normalizedAlias)
            if (entity != null) {
                val decrypted = decryptApiCredentialsKey(entity, cryptoManager)
                if (decrypted != null) {
                    if (decrypted != cached) {
                        apiKeyManager.saveFromRemote(normalizedAlias, decrypted)
                    }
                    return decrypted
                }
            }
            return cached
        }

        override suspend fun hasApiKey(credentialAlias: String): Boolean {
            val normalizedAlias = credentialAlias.trim().takeIf { it.isNotEmpty() } ?: return false
            if (apiKeyManager.has(normalizedAlias)) return true
            val entity = apiCredentialsDao.getByCredentialAlias(normalizedAlias) ?: return false
            return decryptApiCredentialsKey(entity, cryptoManager) != null
        }

        override fun saveApiKey(
            credentialAlias: String,
            apiKey: String,
        ) {
            apiKeyManager.save(credentialAlias, apiKey)
        }

        override fun deleteApiKey(credentialAlias: String) {
            apiKeyManager.delete(credentialAlias)
        }
    }
