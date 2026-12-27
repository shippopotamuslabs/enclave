package com.browntowndev.enclave.application.port.security

import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.config.isRelayBoundTts
import com.browntowndev.enclave.domain.model.inference.ApiProvider

interface ApiKeyProviderPort {
    suspend fun getApiKey(credentialAlias: String): String?

    /** True iff a key is present under [credentialAlias], without returning the secret (ENC-1172). */
    suspend fun hasApiKey(credentialAlias: String): Boolean

    fun saveApiKey(
        credentialAlias: String,
        apiKey: String,
    )

    /** Removes any key stored under [credentialAlias] (ENC-1172 legacy migration). */
    fun deleteApiKey(credentialAlias: String)
}

/**
 * Credential lookup for a provider-scoped TTS asset: the single home
 * of the speech-relay credential bypasses (ENC-1158, ENC-1167).
 * Relay-bound branches ([isRelayBoundTts]) have no device key —
 * `PROVIDED` meters the server-held key and vaulted xAI unwraps
 * server-side from its credential id — so they resolve without a
 * lookup. Every other provider delegates to [getApiKey] with the
 * asset's [credentialAlias].
 */
suspend fun ApiKeyProviderPort.getApiKeyForProvider(
    provider: ApiProvider,
    credentialAlias: String,
): String? =
    if (isRelayBoundTts(provider, credentialAlias)) {
        ""
    } else {
        getApiKey(credentialAlias)
    }

/**
 * Resolves the single [TtsCredential] a TTS factory consumes, at the
 * use-case boundary (ENC-1167): relay-bound branches resolve from the
 * domain predicate without a device-key lookup, every other provider
 * wraps its device key. Null only when a required device key is
 * missing, preserving the callers' existing not-found failure.
 */
suspend fun ApiKeyProviderPort.resolveTtsCredential(
    provider: ApiProvider,
    credentialAlias: String,
): TtsCredential? =
    if (isRelayBoundTts(provider, credentialAlias)) {
        if (provider == ApiProvider.PROVIDED) {
            TtsCredential.Provided
        } else {
            ByokVaultCredentialMarker.vaultCredentialIdFromAlias(credentialAlias)
                ?.let { TtsCredential.Vaulted(it) }
        }
    } else {
        getApiKey(credentialAlias)?.let { TtsCredential.DeviceKey(it) }
    }
