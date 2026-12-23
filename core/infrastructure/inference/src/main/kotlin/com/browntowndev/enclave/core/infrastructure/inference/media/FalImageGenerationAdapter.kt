package com.browntowndev.enclave.core.infrastructure.inference.media

import com.browntowndev.enclave.application.port.inference.PROVIDED_IMAGE_GENERATION_FUNCTION
import com.browntowndev.enclave.core.infrastructure.inference.fal.FalService
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.VisualGenerationSettings
import com.browntowndev.enclave.domain.model.media.withClampedGenerationCount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.Base64
import javax.inject.Inject

/**
 * fal image generation through the `providedImageGeneration` function
 * (ENC-1164/1165). The function runs the fal queue server-side and
 * returns the final fal result JSON, parsed here with the same
 * [FalService] media-URL extraction the direct queue path used.
 * [vaultCredentialId] is non-null only when the media asset's credential
 * is vaulted; null runs the Provided (allowlisted, metered) branch.
 */
open class FalImageGenerationAdapter
    @Inject
    constructor(
        private val falService: FalService,
        private val providedMediaClient: ProvidedMediaClient,
    ) {
        open suspend fun generateImage(
            prompt: String,
            vaultCredentialId: String?,
            modelId: String,
            settings: GenerationSettings,
            referenceImage: ByteArray? = null,
            supportsEdit: Boolean = false,
        ): Result<List<ByteArray>> =
            withContext(Dispatchers.IO) {
                try {
                    val visualSettings = requireVisualGenerationSettings(settings)
                    val generationCount = resolveGenerationCount(settings)
                    val result =
                        providedMediaClient.postResult(
                            functionName = PROVIDED_IMAGE_GENERATION_FUNCTION,
                            body =
                                requestBody(
                                    prompt = prompt,
                                    vaultCredentialId = vaultCredentialId,
                                    modelId = modelId,
                                    settings = settings,
                                    visualSettings = visualSettings,
                                    generationCount = generationCount,
                                    referenceImage = referenceImage,
                                    supportsEdit = supportsEdit,
                                ),
                        )
                    val urls =
                        falService.primaryMediaUrls(result, null).ifEmpty {
                            falService.mediaUrls(result, null)
                        }
                    requireRequestedImageUrls(urls = urls, generationCount = generationCount)
                    Result.success(
                        downloadRequestedImages(
                            urls = urls,
                            generationCount = generationCount,
                        ),
                    )
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (throwable: Throwable) {
                    Result.failure(throwable)
                }
            }

        private fun requireVisualGenerationSettings(settings: GenerationSettings): VisualGenerationSettings =
            settings as? VisualGenerationSettings
                ?: throw IllegalArgumentException("Settings must be VisualGenerationSettings")

        private fun resolveGenerationCount(settings: GenerationSettings): Int =
            (settings as? ImageGenerationSettings)
                ?.withClampedGenerationCount()
                ?.generationCount
                ?: 1

        private fun requireRequestedImageUrls(
            urls: List<String>,
            generationCount: Int,
        ) {
            if (urls.isEmpty()) {
                throw IllegalStateException("No fal image URLs returned")
            }
            if (urls.size < generationCount) {
                throw IllegalStateException("Expected $generationCount images from fal, but received ${urls.size}")
            }
        }

        private suspend fun downloadRequestedImages(
            urls: List<String>,
            generationCount: Int,
        ): List<ByteArray> =
            buildList {
                for (url in urls.take(generationCount)) {
                    add(falService.resolveMediaBytes(url))
                }
            }

        private fun requestBody(
            prompt: String,
            vaultCredentialId: String?,
            modelId: String,
            settings: GenerationSettings,
            visualSettings: VisualGenerationSettings,
            generationCount: Int,
            referenceImage: ByteArray?,
            supportsEdit: Boolean,
        ) = buildJsonObject {
            put("model", modelId)
            put("prompt", prompt)
            put("num_images", generationCount)
            put("aspect_ratio", visualSettings.aspectRatio.ratio)
            put("output_format", "png")
            (settings as? ImageGenerationSettings)
                ?.imageResolution
                ?.takeIf { it.isNotBlank() }
                ?.let { put("resolution", it) }
            putReferenceImage(referenceImage, supportsEdit, modelId)
            vaultCredentialId?.takeIf { it.isNotBlank() }?.let { put("credentialId", it) }
        }

        private fun kotlinx.serialization.json.JsonObjectBuilder.putReferenceImage(
            referenceImage: ByteArray?,
            supportsEdit: Boolean,
            modelId: String,
        ) {
            if (referenceImage == null || !supportsEdit) return
            val dataUri = "data:image/png;base64,${Base64.getEncoder().encodeToString(referenceImage)}"
            if (modelId.contains("kontext", ignoreCase = true)) {
                put("image_url", dataUri)
            } else {
                putJsonObject("image") { put("url", dataUri) }
            }
        }
    }
