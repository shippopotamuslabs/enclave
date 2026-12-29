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
 * [TtsProviderId] through the ordinary TTS target path (stored through
 * the PROVIDED encoding, since the synthetic id has no provider row for
 * the foreign key to reference; ENC-1311), and
 * `ResolveAssignedModelSelectionUseCase` resolves that id back to
 * [asset] without a repository lookup. Signed-out users never see the
 * entry; with no assignment, read-aloud behaves exactly as before.
 *
 * The client sends no voice for Provided TTS (ENC-1295): a blank
 * [TtsProviderAsset.voiceName] maps to no voice in relay request
 * validation, and the relay fixes the provided voice server-side
 * (Fish Audio Sarah). The relay also fixes the upstream model
 * server-side, so the asset's [TtsProviderAsset.modelName] is null:
 * there is no client-chosen model to display or send.
 */
object ProvidedTtsAsset {
    /** Reserved assignment id; never a repository row id. */
    val ID: TtsProviderId = TtsProviderId("provided-tts")

    const val DISPLAY_NAME: String = "Enclave Cloud"

    /** No client voice: blank sends no voice; the relay fixes the provided voice server-side. */
    const val DEFAULT_VOICE: String = ""

    val asset: TtsProviderAsset =
        TtsProviderAsset(
            id = ID,
            displayName = DISPLAY_NAME,
            provider = ApiProvider.PROVIDED,
            voiceName = DEFAULT_VOICE,
            modelName = null,
            baseUrl = null,
            credentialAlias = "",
        )

    fun isProvidedTts(id: TtsProviderId?): Boolean = id == ID
}
