package com.browntowndev.enclave.core.infrastructure.inference.media

import com.browntowndev.enclave.application.port.media.VideoGenerationPort
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import com.browntowndev.enclave.domain.model.media.VisualGenerationSettings
import javax.inject.Inject

class VideoGenerationPortImpl
    @Inject
    constructor(
        private val studioRepository: StudioPort,
        private val falAdapter: FalVideoGenerationAdapter,
    ) : VideoGenerationPort {
        override suspend fun generateVideo(
            prompt: String,
            provider: MediaProviderAsset,
            settings: GenerationSettings,
        ): Result<ByteArray> {
            val hasReferenceImage = (settings as? VisualGenerationSettings)?.referenceImageUri != null
            if (hasReferenceImage && MediaTask.IMAGE_TO_VIDEO !in provider.tasks) {
                return Result.failure(IllegalArgumentException("Model '${provider.modelName}' does not support image-to-video."))
            }

            if (provider.provider != ApiProvider.FAL) {
                return Result.failure(
                    UnsupportedOperationException(
                        "Video generation for ${provider.provider.displayName} is not available through Enclave functions. " +
                            "Use a fal.ai media provider instead.",
                    ),
                )
            }

            // ENC-950: an unselected fal model is a visible configuration
            // failure — no default model is ever substituted. The selected
            // id (any fal model, listed or not) is forwarded as-is.
            val selectedModelId =
                provider.modelName?.trim()?.takeIf { it.isNotBlank() }
                    ?: return Result.failure(
                        IllegalStateException(
                            "No fal model selected for this media provider. Select a model in Settings.",
                        ),
                    )

            val referenceImageBytes =
                (settings as? VisualGenerationSettings)?.referenceImageUri?.let { uri ->
                    studioRepository.readMediaBytes(uri)
                }

            return falAdapter.generateVideo(
                prompt = prompt,
                vaultCredentialId =
                    ByokVaultCredentialMarker.vaultCredentialIdFromAlias(provider.credentialAlias),
                modelId = selectedModelId,
                settings = settings,
                referenceImage = referenceImageBytes,
                supportsImageToVideo = MediaTask.IMAGE_TO_VIDEO in provider.tasks,
            )
        }
    }
