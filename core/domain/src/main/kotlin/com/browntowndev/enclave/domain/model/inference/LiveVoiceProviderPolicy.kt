package com.browntowndev.enclave.domain.model.inference

/**
 * Live Voice provider policy (ENC-788): one record per provider holding its
 * default model ID, selectable voices, and custom base-URL eligibility.
 * Presentation and the realtime sessions both read these values; neither
 * hardcodes them. Provider eligibility for realtime voice itself lives on
 * [ApiProvider.supportsRealtimeVoice]. A null default model ID means the
 * provider has no Live Voice default; callers that need a string map null
 * at their own boundary.
 */
object LiveVoiceProviderPolicy {
    data class LiveVoiceVoice(
        val id: String,
        val displayName: String,
    )

    private data class ProviderPolicy(
        val defaultModelId: String?,
        val voices: List<LiveVoiceVoice>,
        val supportsCustomBaseUrl: Boolean,
    )

    val openAiVoices: List<LiveVoiceVoice> =
        listOf(
            LiveVoiceVoice("alloy", "Alloy"),
            LiveVoiceVoice("ash", "Ash"),
            LiveVoiceVoice("ballad", "Ballad"),
            LiveVoiceVoice("coral", "Coral"),
            LiveVoiceVoice("echo", "Echo"),
            LiveVoiceVoice("sage", "Sage"),
            LiveVoiceVoice("shimmer", "Shimmer"),
            LiveVoiceVoice("verse", "Verse"),
        )

    val xAiVoices: List<LiveVoiceVoice> =
        listOf(
            LiveVoiceVoice("eve", "Eve"),
            LiveVoiceVoice("ara", "Ara"),
            LiveVoiceVoice("rex", "Rex"),
            LiveVoiceVoice("sal", "Sal"),
            LiveVoiceVoice("leo", "Leo"),
        )

    val googleVoices: List<LiveVoiceVoice> =
        listOf(
            LiveVoiceVoice("Puck", "Puck"),
            LiveVoiceVoice("Charon", "Charon"),
            LiveVoiceVoice("Kore", "Kore"),
            LiveVoiceVoice("Fenrir", "Fenrir"),
            LiveVoiceVoice("Aoede", "Aoede"),
        )

    private val noLiveVoicePolicy =
        ProviderPolicy(defaultModelId = null, voices = emptyList(), supportsCustomBaseUrl = false)

    private fun policyFor(provider: ApiProvider): ProviderPolicy =
        when (provider) {
            ApiProvider.OPENAI ->
                ProviderPolicy(
                    defaultModelId = "gpt-4o-realtime-preview",
                    voices = openAiVoices,
                    supportsCustomBaseUrl = true,
                )
            ApiProvider.XAI ->
                ProviderPolicy(
                    defaultModelId = "grok-voice-think-fast-1.0",
                    voices = xAiVoices,
                    supportsCustomBaseUrl = true,
                )
            ApiProvider.GOOGLE ->
                ProviderPolicy(
                    defaultModelId = "gemini-2.0-flash-live-001",
                    voices = googleVoices,
                    supportsCustomBaseUrl = false,
                )
            else -> noLiveVoicePolicy
        }

    fun defaultModelId(provider: ApiProvider): String? = policyFor(provider).defaultModelId

    fun voicesForProvider(provider: ApiProvider): List<LiveVoiceVoice> = policyFor(provider).voices

    /** Providers whose realtime endpoint accepts a user-supplied base URL override. */
    fun supportsCustomBaseUrl(provider: ApiProvider): Boolean = policyFor(provider).supportsCustomBaseUrl
}
