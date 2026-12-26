package com.browntowndev.enclave.domain.model.inference

/**
 * TTS provider policy (ENC-788): one record per provider holding its default
 * model ID, model-discovery eligibility, and custom base-URL eligibility.
 * Presentation reads these values (via `ApiProviderUi` mirrors); neither side
 * hardcodes them. Provider eligibility for TTS configuration itself lives on
 * [ApiProvider.supportsMediaGeneration]; the per-provider voices stay in
 * [TtsVoices]. A null default model ID means the provider has no TTS default;
 * both pre-move consumers gated on discovery eligibility (Google), so
 * the previous `else -> "gemini-3.1-flash-tts-preview"` fallback was never
 * displayed or persisted for any other provider.
 */
object TtsProviderPolicy {
    private data class ProviderPolicy(
        val defaultModelId: String?,
        val supportsModelDiscovery: Boolean,
        val supportsCustomBaseUrl: Boolean,
    )

    private val noTtsPolicy =
        ProviderPolicy(defaultModelId = null, supportsModelDiscovery = false, supportsCustomBaseUrl = false)

    private fun policyFor(provider: ApiProvider): ProviderPolicy =
        when (provider) {
            ApiProvider.GOOGLE ->
                ProviderPolicy(
                    defaultModelId = "gemini-3.1-flash-tts-preview",
                    supportsModelDiscovery = true,
                    supportsCustomBaseUrl = false,
                )
            // FAL intentionally has no row (ENC-1168): direct fal TTS was
            // deleted with no replacement lane, so fal TTS assignments are
            // unsupported at every surface (form, save, playback).
            // Relay hardcodes api.openai.com/v1/audio/speech, so custom base URLs are unsupported.
            ApiProvider.OPENAI ->
                ProviderPolicy(
                    defaultModelId = null,
                    supportsModelDiscovery = false,
                    supportsCustomBaseUrl = false,
                )
            else -> noTtsPolicy
        }

    fun defaultModelId(provider: ApiProvider): String? = policyFor(provider).defaultModelId

    /** Providers whose model list can be discovered (and then picked) in the TTS form. */
    fun supportsModelDiscovery(provider: ApiProvider): Boolean = policyFor(provider).supportsModelDiscovery

    /**
     * Providers the TTS form may offer. Media-generation providers minus
     * fal (ENC-1168: direct fal TTS deleted; the Provided TTS entry is
     * the synthetic `ProvidedTtsAsset`, not this list).
     */
    fun isSupported(provider: ApiProvider): Boolean =
        provider.supportsMediaGeneration && provider != ApiProvider.FAL

    /** Providers whose TTS endpoint accepts a user-supplied base URL override. */
    fun supportsCustomBaseUrl(provider: ApiProvider): Boolean = policyFor(provider).supportsCustomBaseUrl
}
