package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ApiProvider

/**
 * The single credential value a TTS factory consumes (ENC-1167),
 * resolved once at the use-case boundary from the asset's provider and
 * credential alias: exactly one branch applies, so factories never
 * re-derive the relay/device split from an `(apiKey, alias)` pair (and
 * the empty-string `apiKey` sentinel for relay providers is gone).
 */
sealed interface TtsCredential {
    /** Relay metered branch: no client credential (`credentialId` omitted). */
    data object Provided : TtsCredential

    /** Relay BYOK branch: the server-vault credential id, unwrapped server-side. */
    data class Vaulted(
        val credentialId: String,
    ) : TtsCredential

    /** Direct provider branch: the device key for the provider's own API. */
    data class DeviceKey(
        val apiKey: String,
    ) : TtsCredential
}

/**
 * True when a TTS request routes through the speech relay:
 * [ApiProvider.PROVIDED] always uses the relay's Provided branch, and
 * any non-fal vaulted credential runs through the relay's BYOK branch,
 * where the server resolves the provider from the vault record.
 */
fun isRelayBoundTts(
    provider: ApiProvider,
    credentialAlias: String,
): Boolean =
    provider == ApiProvider.PROVIDED ||
        (
            provider != ApiProvider.FAL &&
                ByokVaultCredentialMarker.vaultCredentialIdFromAlias(credentialAlias) != null
        )
