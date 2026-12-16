package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.decryptLegacyFallback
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
            val cached = apiKeyManager.get(credentialAlias)?.takeIf { it.isNotBlank() }
            if (cached != null) return cached
            val normalizedAlias = credentialAlias.trim().takeIf { it.isNotEmpty() } ?: return null
            return recoverKeyFromCredentials(normalizedAlias)
        }

        override fun saveApiKey(
            credentialAlias: String,
            apiKey: String,
        ) {
            apiKeyManager.save(credentialAlias, apiKey)
        }

        private suspend fun recoverKeyFromCredentials(normalizedAlias: String): String? {
            val entity = apiCredentialsDao.getByCredentialAlias(normalizedAlias) ?: return null
            val encryptedKey = entity.encryptedApiKey ?: return null
            if (!cryptoManager.hasCachedKey()) return null
            val plaintext =
                cryptoManager
                    .decryptLegacyFallback(
                        encryptedKey,
                        AadContext("ApiCredentialsEntity", "encryptedApiKey", entity.id.value).toBytes(),
                    ).getOrNull()
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: return null
            apiKeyManager.saveFromRemote(normalizedAlias, plaintext)
            return plaintext
        }
    }
