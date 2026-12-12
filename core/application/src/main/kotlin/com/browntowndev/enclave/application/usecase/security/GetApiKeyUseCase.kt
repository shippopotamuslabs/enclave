package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import javax.inject.Inject

/** Thin boundary over credential lookup (ENC-651). */
open class GetApiKeyUseCase
    @Inject
    constructor(
        private val apiKeyProvider: ApiKeyProviderPort,
    ) {
        open suspend fun getApiKey(credentialAlias: String): String? = apiKeyProvider.getApiKey(credentialAlias)
    }
