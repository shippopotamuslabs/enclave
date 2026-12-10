package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ApiKeyProviderImpl
    @Inject
    constructor(
        private val apiKeyManager: ApiKeyManager,
    ) : ApiKeyProviderPort {
        override suspend fun getApiKey(credentialAlias: String): String? = apiKeyManager.get(credentialAlias)

        override fun saveApiKey(
            credentialAlias: String,
            apiKey: String,
        ) {
            apiKeyManager.save(credentialAlias, apiKey)
        }
    }
