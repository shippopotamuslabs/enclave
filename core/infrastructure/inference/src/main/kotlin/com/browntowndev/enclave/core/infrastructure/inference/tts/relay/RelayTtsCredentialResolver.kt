package com.browntowndev.enclave.core.infrastructure.inference.tts.relay

import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.config.isRelayBoundTts
import com.browntowndev.enclave.domain.model.error.SpeechRelayException
import com.browntowndev.enclave.domain.model.inference.ApiProvider

/** Key branch a relay TTS session runs on, resolved client-side (ENC-1167). */
internal sealed interface RelayCredential {
    /** No `credentialId`: the relay's Provided key, metered server-side. */
    data object Provided : RelayCredential

    /** `credentialId` present: the user's BYOK vault credential, unmetered. */
    data class Vaulted(val credentialId: String) : RelayCredential
}

/**
 * Resolves the relay key branch for a TTS asset from its sealed
 * [TtsCredential], fail-closed: any credential that cannot prove the
 * relay-bound branch for its provider throws instead of silently
 * degrading to the metered Provided branch (which would spend the
 * shared pool on a BYOK selection).
 */
internal fun interface RelayTtsCredentialResolver {
    fun resolve(
        provider: ApiProvider,
        credential: TtsCredential,
    ): RelayCredential
}

/** Production resolver over the domain relay-bound predicate ([isRelayBoundTts]). */
internal object DefaultRelayTtsCredentialResolver : RelayTtsCredentialResolver {
    override fun resolve(
        provider: ApiProvider,
        credential: TtsCredential,
    ): RelayCredential =
        when (credential) {
            TtsCredential.Provided ->
                if (isRelayBoundTts(provider, credentialAlias = "")) {
                    RelayCredential.Provided
                } else {
                    throw SpeechRelayException.VaultCredentialRequired()
                }
            is TtsCredential.Vaulted -> {
                val alias = ByokVaultCredentialMarker.aliasFor(credential.credentialId)
                if (isRelayBoundTts(provider, alias)) {
                    RelayCredential.Vaulted(credential.credentialId)
                } else {
                    throw SpeechRelayException.VaultCredentialRequired()
                }
            }
            is TtsCredential.DeviceKey -> throw SpeechRelayException.VaultCredentialRequired()
        }
}
