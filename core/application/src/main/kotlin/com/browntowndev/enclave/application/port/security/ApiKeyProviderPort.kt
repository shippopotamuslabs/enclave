package com.browntowndev.enclave.application.port.security

import com.browntowndev.enclave.domain.model.inference.ApiProvider

interface ApiKeyProviderPort {
    suspend fun getApiKey(credentialAlias: String): String?

    fun saveApiKey(
        credentialAlias: String,
        apiKey: String,
    )
}

/**
 * Credential lookup for a provider-scoped TTS asset (ENC-1158): the
 * single home of the Provided-TTS credential bypass. `PROVIDED` has no
 * user credential — the server holds the upstream key and the client
 * authenticates with the signed-in ID token instead — so it resolves
 * to `""` without a lookup, by provider alone. Every other provider
 * delegates to [getApiKey] with the asset's [credentialAlias].
 */
suspend fun ApiKeyProviderPort.getApiKeyForProvider(
    provider: ApiProvider,
    credentialAlias: String,
): String? =
    if (provider == ApiProvider.PROVIDED) {
        ""
    } else {
        getApiKey(credentialAlias)
    }
