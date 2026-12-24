package com.browntowndev.enclave.core.infrastructure.inference.media

import com.browntowndev.enclave.application.port.media.GpuCapabilityPort
import com.browntowndev.enclave.application.port.media.ImageGenerationPort
import com.browntowndev.enclave.application.port.media.LOCAL_IMAGE_GENERATION_UNSUPPORTED_MESSAGE
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.MediaProviderPort
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.application.usecase.media.fetchFalInputSchema
import com.browntowndev.enclave.core.infrastructure.inference.media.local.LocalStableDiffusionImageGenerator
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import com.browntowndev.enclave.domain.model.media.ImageGenerationProgress
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.ImageGenerationTarget
import com.browntowndev.enclave.domain.model.media.ReferenceImageField
import com.browntowndev.enclave.domain.model.media.VisualGenerationSettings
import com.browntowndev.enclave.domain.model.media.withClampedGenerationCount
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

class ImageGenerationPortImpl
    // ENC-943 (LongParameterList, 8 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val studioRepository: StudioPort,
        private val mediaProviderRepository: MediaProviderPort,
        private val gpuCapabilityPort: GpuCapabilityPort,
        private val localStableDiffusionImageGenerator: LocalStableDiffusionImageGenerator,
        private val falAdapter: FalImageGenerationAdapter,
        private val apiModelCatalog: ApiModelCatalogPort,
        private val apiKeyProvider: ApiKeyProviderPort,
        private val loggingPort: LoggingPort,
    ) : ImageGenerationPort {
        override suspend fun generateImage(
            prompt: String,
            target: ImageGenerationTarget,
            settings: GenerationSettings,
            onProgress: (ImageGenerationProgress) -> Unit,
        ): Result<List<ByteArray>> =
            when (target) {
                is ImageGenerationTarget.LocalStableDiffusion -> generateLocal(prompt, target, settings, onProgress)
                is ImageGenerationTarget.Remote -> generateRemote(prompt, target, settings)
            }

        private suspend fun generateLocal(
            prompt: String,
            target: ImageGenerationTarget.LocalStableDiffusion,
            settings: GenerationSettings,
            onProgress: (ImageGenerationProgress) -> Unit,
        ): Result<List<ByteArray>> {
            if (!gpuCapabilityPort.isLocalImageGenerationSupported()) {
                return Result.failure(IllegalStateException(LOCAL_IMAGE_GENERATION_UNSUPPORTED_MESSAGE))
            }

            val imageSettings =
                settings as? ImageGenerationSettings
                    ?: return Result.failure(
                        IllegalArgumentException("Local image generation requires image settings."),
                    )

            val generationCount = imageSettings.withClampedGenerationCount().generationCount
            val generatedImages = mutableListOf<ByteArray>()

            repeat(generationCount) { index ->
                val iterationSettings = imageSettingsForGenerationIteration(imageSettings, index)
                val iterationResult =
                    localStableDiffusionImageGenerator
                        .generate(
                            prompt = prompt,
                            target = target,
                            settings = iterationSettings,
                            onProgress = onProgress,
                        ).mapCatching { result ->
                            try {
                                result.outputFileReferences.map { outputFileReference ->
                                    studioRepository.readMediaBytes(outputFileReference)
                                        ?: throw IllegalStateException("Local image generation failed.")
                                }
                            } finally {
                                result.outputFileReferences.forEach { outputFileReference ->
                                    java.io.File(outputFileReference).delete()
                                }
                            }
                        }

                iterationResult
                    .onSuccess { generatedImages += it }
                    .onFailure {
                        return if (generatedImages.isEmpty()) {
                            Result.failure(it)
                        } else {
                            Result.success(generatedImages)
                        }
                    }
            }

            return Result.success(generatedImages)
        }

        private fun imageSettingsForGenerationIteration(
            settings: ImageGenerationSettings,
            index: Int,
        ): ImageGenerationSettings {
            val explicitSeed = settings.seed.toLongOrNull()
            return settings.copy(
                generationCount = 1,
                seed = if (explicitSeed != null) (explicitSeed + index).toString() else settings.seed,
            )
        }

        private suspend fun generateRemote(
            prompt: String,
            target: ImageGenerationTarget.Remote,
            settings: GenerationSettings,
        ): Result<List<ByteArray>> {
            val provider =
                mediaProviderRepository.getMediaProvider(target.providerAssetId)
                    ?: return Result.failure(IllegalStateException("Assigned media provider not found"))

            // ENC-950 (PR-Agent B): an unselected model is a visible
            // configuration failure, checked first — before reference/task
            // handling — so the diagnostic names the real problem instead
            // of a misleading task-support message. No default model is
            // ever substituted.
            val selectedModelId =
                provider.selectedModelIdOrNull()
                    ?: return Result.failure(
                        IllegalStateException(
                            "No fal model selected for this media provider. Select a model in Settings.",
                        ),
                    )

            val hasReferenceImage = (settings as? VisualGenerationSettings)?.referenceImageUri != null
            if (hasReferenceImage && MediaTask.EDIT_IMAGE !in provider.tasks) {
                return Result.failure(IllegalArgumentException("Model '${provider.modelName}' does not support image editing."))
            }

            val referenceImageBytes =
                (settings as? VisualGenerationSettings)?.referenceImageUri?.let { uri ->
                    studioRepository.readMediaBytes(uri)
                }

            return dispatchToProvider(prompt, provider, selectedModelId, settings, referenceImageBytes)
        }

        /**
         * ENC-1165: cloud image generation runs only through the
         * `providedImageGeneration` function (fal). A vaulted fal
         * credential rides as `credentialId`; otherwise the Provided
         * branch pays. Non-fal cloud providers have no server media
         * function and fail supportedly-unsupported instead of calling
         * their APIs directly. ENC-950: [selectedModelId] is the trimmed
         * user-selected id (any fal model, listed or not), guaranteed
         * non-blank by the caller.
         */
        private suspend fun dispatchToProvider(
            prompt: String,
            provider: MediaProviderAsset,
            selectedModelId: String,
            settings: GenerationSettings,
            referenceImageBytes: ByteArray?,
        ): Result<List<ByteArray>> {
            val supportsEdit = MediaTask.EDIT_IMAGE in provider.tasks
            return when (provider.provider) {
                ApiProvider.FAL ->
                    falAdapter.generateImage(
                        prompt = prompt,
                        vaultCredentialId =
                            ByokVaultCredentialMarker.vaultCredentialIdFromAlias(provider.credentialAlias),
                        modelId = selectedModelId,
                        settings = settings,
                        referenceImage = referenceImageBytes,
                        supportsEdit = supportsEdit,
                        referenceImageField =
                            resolveReferenceImageField(
                                provider = provider,
                                modelId = selectedModelId,
                                referenceImageBytes = referenceImageBytes,
                                supportsEdit = supportsEdit,
                            ),
                    )
                else ->
                    Result.failure(
                        UnsupportedOperationException(
                            "Image generation for ${provider.provider.displayName} is not available through Enclave functions. " +
                                "Use a fal.ai media provider instead.",
                        ),
                    )
            }
        }

        /**
         * Best-effort schema lookup for the reference-image field shape
         * (ENC-950), via the shared `fetchFalInputSchema` helper also
         * used by `ResolveMediaProviderCapabilitiesUseCase`. An absent
         * descriptor leaves the adapter's fal-queue flat default in
         * place — visibly, via a warning (message only, never the api
         * key) on both the normal-absence and exception paths.
         * Cancellation always propagates.
         */
        private suspend fun resolveReferenceImageField(
            provider: MediaProviderAsset,
            modelId: String,
            referenceImageBytes: ByteArray?,
            supportsEdit: Boolean,
        ): ReferenceImageField? {
            if (referenceImageBytes == null || !supportsEdit) return null
            val descriptor =
                try {
                    val credential =
                        if (ByokVaultCredentialMarker.vaultCredentialIdFromAlias(provider.credentialAlias) != null) {
                            provider.credentialAlias
                        } else {
                            apiKeyProvider.getApiKey(provider.credentialAlias).orEmpty()
                        }
                    apiModelCatalog.fetchFalInputSchema(provider, credential)?.referenceImageField
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (failure: Exception) {
                    loggingPort.warning(
                        TAG,
                        "fal reference-image schema lookup failed modelId=$modelId " +
                            "provider=${provider.provider} error=${failure.message}",
                    )
                    return null
                }
            if (descriptor == null) {
                loggingPort.warning(
                    TAG,
                    "fal reference-image schema descriptor unavailable modelId=$modelId " +
                        "provider=${provider.provider}; fal-queue flat image_url default will be used",
                )
            }
            return descriptor
        }

        private companion object {
            const val TAG = "ImageGenerationPort"
        }
    }
