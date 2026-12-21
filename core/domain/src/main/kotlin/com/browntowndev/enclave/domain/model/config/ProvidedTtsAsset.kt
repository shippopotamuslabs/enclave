package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ApiProvider

/**
 * The synthetic Provided TTS provider (ENC-1158).
 *
 * Provided TTS has no persisted BYOK asset row and no user credential:
 * the server holds the upstream key, charges the shared pool per call,
 * and the client authenticates with the signed-in user's Firebase ID
 * token. The asset therefore exists only as this constant — settings
 * offers it in the TTS assignment picker for signed-in users (mirroring
 * the Provided chat picker gating), assignment persists just its
 * [TtsProviderId] through the ordinary TTS target path, and
 * `ResolveAssignedModelSelectionUseCase` resolves that id back to
 * [asset] without a repository lookup. Signed-out users never see the
 * entry; with no assignment, read-aloud behaves exactly as before.
 *
 * Voice mirrors the BYOK OpenAI voice set (`TtsVoices` for
 * [ApiProvider.PROVIDED] returns the OpenAI voices): the synthetic
 * asset carries the default voice; per-voice selection would need a
 * persisted asset row and is out of this slice.
 */
object ProvidedTtsAsset {
    /** Reserved assignment id; never a repository row id. */
    val ID: TtsProviderId = TtsProviderId("provided-tts")

    const val DISPLAY_NAME: String = "Provided"

    /** Default voice, mirroring the server and BYOK OpenAI defaults. */
    const val DEFAULT_VOICE: String = "alloy"

    /** Default upstream model, mirroring the server allowlist default. */
    const val DEFAULT_MODEL: String = "tts-1"

    val asset: TtsProviderAsset =
        TtsProviderAsset(
            id = ID,
            displayName = DISPLAY_NAME,
            provider = ApiProvider.PROVIDED,
            voiceName = DEFAULT_VOICE,
            modelName = DEFAULT_MODEL,
            baseUrl = null,
            credentialAlias = "",
        )

    fun isProvidedTts(id: TtsProviderId?): Boolean = id == ID

    fun isProvidedTts(asset: TtsProviderAsset?): Boolean =
        asset != null && (asset.id == ID || asset.provider == ApiProvider.PROVIDED)
}
