@file:Suppress("MatchingDeclarationName")

package com.browntowndev.enclave.core.infrastructure.inference.tts.relay

import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.error.InferenceException
import com.browntowndev.enclave.domain.model.error.SpeechRelayException
import com.browntowndev.enclave.domain.model.inference.ApiProvider

/** Inputs validated before opening a speech-relay TTS session. */
internal data class RelayTtsInput(
    val provider: ApiProvider,
    val credential: TtsCredential,
    val text: String,
    val voice: String,
    val modelId: String? = null,
)

/** Validated relay session inputs: vault branch, voice, and optional catalog model id. */
internal data class RelayTtsRequest(
    val credentialId: String?,
    val voice: String?,
    val model: String? = null,
)

/**
 * Pre-socket validation shared by relay TTS entry points: resolves the
 * credential branch fail-closed and mirrors `relay/src/protocol.ts` bounds
 * without branching on provider or filtering provider-specific voices.
 */
internal fun validateRelayTtsRequest(
    resolver: RelayTtsCredentialResolver,
    input: RelayTtsInput,
): RelayTtsRequest {
    val resolved = resolveCredentialOrThrow(resolver, input.provider, input.credential)
    validateTextOrThrow(input.text)
    val resolvedVoice = validateVoiceOrThrow(input.voice)
    val resolvedModel = validateModelOrThrow(input.modelId)
    return RelayTtsRequest(
        credentialId = (resolved as? RelayCredential.Vaulted)?.credentialId,
        voice = resolvedVoice,
        model = resolvedModel,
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
        throw SpeechRelayException.VaultCredentialRequired(e)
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

private fun validateVoiceOrThrow(voice: String): String? {
    val trimmed = voice.trim().takeIf { it.isNotEmpty() } ?: return null
    if (trimmed.length > RelayTtsProtocol.MAX_VOICE_CHARS) {
        throw SpeechRelayException.ProtocolFailure("voice_too_long")
    }
    return trimmed
}

private fun validateModelOrThrow(modelId: String?): String? {
    val trimmed = modelId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (trimmed.length > RelayTtsProtocol.MAX_MODEL_CHARS) {
        throw SpeechRelayException.ProtocolFailure("model_too_long")
    }
    if (!RelayTtsProtocol.MODEL_ID_PATTERN.matches(trimmed) || trimmed.contains("..")) {
        throw SpeechRelayException.ProtocolFailure("model_invalid")
    }
    return trimmed
}
