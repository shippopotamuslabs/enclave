@file:Suppress("MatchingDeclarationName")

package com.browntowndev.enclave.core.infrastructure.inference.tts.relay

import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.error.InferenceException
import com.browntowndev.enclave.domain.model.error.SpeechRelayException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.TtsVoices

/** Validated relay session inputs: vault branch and wire voice (null = relay default). */
internal data class RelayTtsRequest(
    val credentialId: String?,
    val voice: String?,
)

private val XAI_VOICE_IDS: Set<String> = TtsVoices.xAiVoices.mapTo(mutableSetOf()) { it.id }

/**
 * Pre-socket validation shared by every relay TTS entry point: resolves
 * the credential branch fail-closed, admits only xAI voice slugs
 * (blank omits the voice so the relay default applies; OpenAI slugs
 * are rejected typed, never forwarded), and enforces the relay's
 * text bounds (`relay/src/protocol.ts`). Throws
 * [InferenceException] subtypes; no socket opens on failure.
 */
internal fun validateRelayTtsRequest(
    resolver: RelayTtsCredentialResolver,
    provider: ApiProvider,
    credential: TtsCredential,
    text: String,
    voice: String,
): RelayTtsRequest {
    val resolved = resolveCredentialOrThrow(resolver, provider, credential)
    validateTextOrThrow(text)
    return RelayTtsRequest(
        credentialId = (resolved as? RelayCredential.Vaulted)?.credentialId,
        voice = resolveVoiceOrThrow(voice),
    )
}

private fun resolveCredentialOrThrow(
    resolver: RelayTtsCredentialResolver,
    provider: ApiProvider,
    credential: TtsCredential,
): RelayCredential =
    try {
        resolver.resolve(provider, credential)
    } catch (e: InferenceException) {
        throw e
    } catch (e: Exception) {
        // Fail-closed: an unresolvable credential never falls back
        // to the metered Provided branch.
        throw SpeechRelayException.VaultCredentialRequired(e)
    }

private fun resolveVoiceOrThrow(voice: String): String? {
    val trimmedVoice = voice.trim()
    return when {
        trimmedVoice.isEmpty() -> null
        trimmedVoice in XAI_VOICE_IDS -> trimmedVoice
        else -> throw SpeechRelayException.UnsupportedVoice(trimmedVoice)
    }
}

private fun validateTextOrThrow(text: String) {
    val reason =
        when {
            text.isBlank() -> "text_blank"
            text.length > RelayTtsProtocol.MAX_TTS_TEXT_CHARS -> "text_too_long"
            else -> null
        }
    reason?.let { throw SpeechRelayException.ProtocolFailure(it) }
}
