package com.browntowndev.enclave.domain.model.inference

/**
 * Static configuration of available TTS voices for supported providers.
 */
object TtsVoices {
    data class TtsVoice(
        val id: String,
        val displayName: String,
    )

    val openAiVoices =
        listOf(
            TtsVoice("alloy", "Alloy"),
            TtsVoice("echo", "Echo"),
            TtsVoice("fable", "Fable"),
            TtsVoice("onyx", "Onyx"),
            TtsVoice("nova", "Nova"),
            TtsVoice("shimmer", "Shimmer"),
        )

    val xAiVoices =
        listOf(
            TtsVoice("eve", "Eve (Default)"),
            TtsVoice("ara", "Ara (Warm)"),
            TtsVoice("rex", "Rex (Professional)"),
            TtsVoice("sal", "Sal (Smooth)"),
            TtsVoice("leo", "Leo (Authoritative)"),
        )

    val googleVoices =
        listOf(
            TtsVoice("Puck", "Puck (Gemini)"),
            TtsVoice("Kore", "Kore (Gemini)"),
            TtsVoice("Charon", "Charon (Gemini)"),
            TtsVoice("Aoede", "Aoede (Gemini)"),
            TtsVoice("Fenrir", "Fenrir (Gemini)"),
            TtsVoice("Zephyr", "Zephyr (Gemini)"),
        )

    val falVoices =
        listOf(
            TtsVoice("Wise_Woman", "Wise Woman"),
            TtsVoice("Friendly_Person", "Friendly Person"),
            TtsVoice("Inspirational_girl", "Inspirational Girl"),
            TtsVoice("Deep_Voice_Man", "Deep Voice Man"),
        )

    fun getVoicesForProvider(provider: ApiProvider): List<TtsVoice> =
        when (provider) {
            ApiProvider.OPENAI -> openAiVoices
            ApiProvider.XAI -> xAiVoices
            ApiProvider.GOOGLE -> googleVoices
            ApiProvider.FAL -> falVoices
            // Provided TTS offers no client voices (ENC-1295): the speech
            // relay fixes the provided voice server-side (Fish Audio Sarah),
            // so the client sends no voice for PROVIDED.
            ApiProvider.PROVIDED -> emptyList()
            else -> emptyList()
        }
}
