package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.ImageGenerationTarget
import com.browntowndev.enclave.domain.model.media.StudioModelOverride
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.MediaProviderPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

class ResolveAssignedImageGenerationTargetUseCase
    @Inject
    constructor(
        private val defaultModelRepository: DefaultModelPort,
        private val mediaProviderRepository: MediaProviderPort,
        private val localStableDiffusionTargetResolver: LocalStableDiffusionTargetResolver,
    ) {
        suspend operator fun invoke(
            modelType: ModelType = ModelType.IMAGE_GENERATION,
            override: StudioModelOverride? = null,
        ): Result<ImageGenerationTarget> {
            val resolved = override?.let { resolveOverride(it) }
            if (resolved != null) {
                return resolved
            }
            if (modelType != ModelType.IMAGE_GENERATION && modelType != ModelType.IMAGE_EDIT) {
                return Result.failure(IllegalArgumentException("Unsupported image model slot: $modelType"))
            }
            val assignment =
                suspendRunCatching { defaultModelRepository.getDefault(modelType) }
                    .getOrElse { return Result.failure(it) }
                    ?: return Result.failure(IllegalStateException(modelType.noAssignmentMessage()))

            val mediaProviderId = assignment.mediaProviderId
            val localConfigId = assignment.localConfigId
            return when {
                mediaProviderId != null ->
                    suspendRunCatching { resolveRemote(modelType, mediaProviderId) }
                localConfigId != null ->
                    suspendRunCatching { localStableDiffusionTargetResolver.resolve(localConfigId) }
                else -> Result.failure(IllegalStateException(modelType.noAssignmentMessage()))
            }
        }

        /**
         * Short-circuits slot resolution when an ephemeral override is present so the default
         * slot is never consulted (MD01). Local → on-device diffusion; MediaProvider → remote;
         * Api → fails fast (no API-config execution path for image generation).
         */
        private suspend fun resolveOverride(override: StudioModelOverride): Result<ImageGenerationTarget>? =
            when (override) {
                is StudioModelOverride.Local ->
                    suspendRunCatching {
                        localStableDiffusionTargetResolver.resolve(override.configId)
                    }
                is StudioModelOverride.MediaProvider ->
                    Result.success(
                        ImageGenerationTarget.Remote(
                            providerAssetId = override.providerId,
                            providerDisplayName = override.displayName,
                        ),
                    )
                is StudioModelOverride.Api ->
                    Result.failure(
                        IllegalArgumentException(
                            "API configuration overrides are not supported for image generation.",
                        ),
                    )
            }

        private suspend fun resolveRemote(
            modelType: ModelType,
            mediaProviderId: MediaProviderId,
        ): ImageGenerationTarget {
            val provider =
                mediaProviderRepository.getMediaProvider(mediaProviderId)
                    ?: throw IllegalStateException(modelType.noAssignmentMessage())
            return ImageGenerationTarget.Remote(
                providerAssetId = provider.id,
                providerDisplayName = provider.displayName,
            )
        }

        private companion object {
            fun ModelType.noAssignmentMessage(): String =
                when (this) {
                    ModelType.IMAGE_EDIT -> "No image edit model assigned."
                    else -> "No image generation model assigned."
                }
        }
    }
