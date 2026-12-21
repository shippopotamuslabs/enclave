package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.application.port.security.getApiKeyForProvider
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import javax.inject.Inject

/** Thin boundary over credential lookup (ENC-651). */
open class GetApiKeyUseCase
    @Inject
    constructor(
        private val apiKeyProvider: ApiKeyProviderPort,
    ) {
        open suspend fun getApiKey(credentialAlias: String): String? = apiKeyProvider.getApiKey(credentialAlias)

        /** Provider-scoped lookup; the Provided bypass lives in [getApiKeyForProvider]. */
        open suspend fun getApiKeyForProvider(
            provider: ApiProvider,
            credentialAlias: String,
        ): String? = apiKeyProvider.getApiKeyForProvider(provider, credentialAlias)
    }
