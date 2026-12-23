package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.security.resolveTtsCredential
import com.browntowndev.enclave.application.usecase.settings.ResolveAssignedModelSelectionUseCase
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.inference.TtsServiceFactoryPort
import com.browntowndev.enclave.application.port.media.AudioPlayerPort
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

class PlayTtsAudioUseCase
    @Inject
    constructor(
        private val resolveAssignedModelSelectionUseCase: ResolveAssignedModelSelectionUseCase,
        private val ttsServiceFactory: TtsServiceFactoryPort,
        private val audioPlayer: AudioPlayerPort,
        private val apiKeyProvider: ApiKeyProviderPort,
    ) {
        suspend operator fun invoke(text: String): Result<Unit> {
            val selection =
                resolveAssignedModelSelectionUseCase(ModelType.TTS)
                    ?: return Result.failure(IllegalStateException("No TTS provider assigned."))

            val ttsAsset =
                selection.ttsAsset
                    ?: return Result.failure(IllegalStateException("Assigned TTS model selection is invalid."))

            val credential =
                apiKeyProvider.resolveTtsCredential(ttsAsset.provider, ttsAsset.credentialAlias)
                    ?: return Result.failure(
                        IllegalStateException("API key not found for TTS provider: ${ttsAsset.displayName}"),
                    )

            return suspendRunCatching {
                val ttsService =
                    ttsServiceFactory.create(
                        provider = ttsAsset.provider,
                        credential = credential,
                        baseUrl = ttsAsset.baseUrl,
                    )

                val audioBytes =
                    ttsService
                        .synthesizeSpeech(
                            text = text,
                            voice = ttsAsset.voiceName,
                            modelId = ttsAsset.modelName,
                        ).getOrThrow()

                audioPlayer.playAudio(audioBytes)
            }
        }

        fun stop() {
            audioPlayer.stop()
        }
    }
