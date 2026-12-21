package com.browntowndev.enclave.domain.model.inference

/**
 * Live Voice provider policy (ENC-788): default model IDs, selectable voices,
 * and custom base-URL eligibility per provider. Presentation reads these
 * values; it never hardcodes them. Provider eligibility for realtime voice
 * itself lives on [ApiProvider.supportsRealtimeVoice].
 */
object LiveVoiceProviderPolicy {
    data class LiveVoiceVoice(
        val id: String,
        val displayName: String,
    )

    fun defaultModelId(provider: ApiProvider): String =
        when (provider) {
            ApiProvider.OPENAI -> "gpt-4o-realtime-preview"
            ApiProvider.XAI -> "grok-voice-think-fast-1.0"
            ApiProvider.GOOGLE -> "gemini-2.0-flash-live-001"
            else -> ""
        }

    fun voicesForProvider(provider: ApiProvider): List<LiveVoiceVoice> =
        when (provider) {
            ApiProvider.OPENAI ->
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
            ApiProvider.XAI ->
                listOf(
                    LiveVoiceVoice("eve", "Eve"),
                    LiveVoiceVoice("ara", "Ara"),
                    LiveVoiceVoice("rex", "Rex"),
                    LiveVoiceVoice("sal", "Sal"),
                    LiveVoiceVoice("leo", "Leo"),
                )
            ApiProvider.GOOGLE ->
                listOf(
                    LiveVoiceVoice("Puck", "Puck"),
                    LiveVoiceVoice("Charon", "Charon"),
                    LiveVoiceVoice("Kore", "Kore"),
                    LiveVoiceVoice("Fenrir", "Fenrir"),
                    LiveVoiceVoice("Aoede", "Aoede"),
                )
            else -> emptyList()
        }

    /** Providers whose realtime endpoint accepts a user-supplied base URL override. */
    fun supportsCustomBaseUrl(provider: ApiProvider): Boolean =
        provider == ApiProvider.OPENAI || provider == ApiProvider.XAI
}
