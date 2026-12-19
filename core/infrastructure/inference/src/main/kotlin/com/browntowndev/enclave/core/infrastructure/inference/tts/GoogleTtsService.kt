package com.browntowndev.enclave.core.infrastructure.inference.tts

import com.browntowndev.enclave.application.port.inference.TtsServicePort
import com.google.genai.Models
import com.google.genai.types.GenerateContentConfig
import com.google.genai.types.PrebuiltVoiceConfig
import com.google.genai.types.SpeechConfig
import com.google.genai.types.VoiceConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

class GoogleTtsService
    @Inject
    constructor(
        private val modelsApiProvider: () -> Models,
    ) : TtsServicePort {
        override suspend fun synthesizeSpeech(
            text: String,
            voice: String,
            modelId: String?,
        ): Result<ByteArray> =
            withContext(Dispatchers.IO) {
                runCatching {
                    val resolvedVoice =
                        if (voice.contains(":")) {
                            // Legacy Cloud TTS voice format "languageCode:voiceName" is no longer supported.
                            // The Cloud TTS API requires OAuth 2.0 credentials which are incompatible with
                            // the BYOK AI Studio API key model. Fall back to Puck (default Gemini voice).
                            "Puck"
                        } else {
                            voice
                        }

                    val modelsApi = modelsApiProvider()
                    val config =
                        GenerateContentConfig
                            .builder()
                            .responseModalities(listOf("audio"))
                            .speechConfig(
                                SpeechConfig
                                    .builder()
                                    .voiceConfig(
                                        VoiceConfig
                                            .builder()
                                            .prebuiltVoiceConfig(
                                                PrebuiltVoiceConfig
                                                    .builder()
                                                    .voiceName(resolvedVoice)
                                                    .build(),
                                            ).build(),
                                    ).build(),
                            ).build()

                    val resolvedModelId = modelId?.takeIf { it.isNotBlank() } ?: "gemini-3.1-flash-tts-preview"
                    val response = modelsApi.generateContent(resolvedModelId, text, config)
                    val candidate = response.candidates().get().get(0)
                    val content = candidate.content().get()
                    val part = content.parts().get().get(0)
                    val pcmData =
                        part
                            .inlineData()
                            .get()
                            .data()
                            .get()
                    // Gemini TTS returns raw PCM 16-bit 24kHz mono audio without a container header.
                    // MediaPlayer requires a WAV/RIFF header to play PCM, so wrap it before returning.
                    GeminiPcmWav.wrapPcmInWav(pcmData)
                }
            }
    }
