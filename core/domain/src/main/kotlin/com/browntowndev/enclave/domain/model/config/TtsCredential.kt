package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ApiProvider

/**
 * The single credential value a TTS factory consumes, resolved once at
 * the use-case boundary from the asset's provider and credential alias.
 */
sealed interface TtsCredential {
    /** Relay metered branch: no client credential (`credentialId` omitted). */
    data object Provided : TtsCredential

    /** Relay BYOK branch: the server-vault credential id, unwrapped server-side. */
    data class Vaulted(
        val credentialId: String,
    ) : TtsCredential

    /** Direct provider branch (legacy; rejected by the speech relay). */
    data class DeviceKey(
        val apiKey: String,
    ) : TtsCredential
}

/** True when [this] provider routes cloud TTS through the speech relay. */
val ApiProvider.isCloudTtsRelayProvider: Boolean
    get() =
        this == ApiProvider.PROVIDED ||
            this == ApiProvider.XAI ||
            this == ApiProvider.OPENAI ||
            this == ApiProvider.GOOGLE

/**
 * True when a TTS request routes through the speech relay:
 * [ApiProvider.PROVIDED] always uses the relay's Provided branch, and
 * vaulted credentials for relay-supported cloud TTS providers use the
 * BYOK branch, where the server resolves the provider from the vault record.
 */
fun isRelayBoundTts(
    provider: ApiProvider,
    credentialAlias: String,
): Boolean =
    provider == ApiProvider.PROVIDED ||
        (
            provider.isCloudTtsRelayProvider &&
                ByokVaultCredentialMarker.vaultCredentialIdFromAlias(credentialAlias) != null
        )
