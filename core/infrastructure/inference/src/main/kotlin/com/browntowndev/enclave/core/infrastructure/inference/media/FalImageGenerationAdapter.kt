package com.browntowndev.enclave.core.infrastructure.inference.media

import com.browntowndev.enclave.application.port.inference.PROVIDED_IMAGE_GENERATION_FUNCTION
import com.browntowndev.enclave.core.infrastructure.inference.fal.FalService
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.ReferenceImageField
import com.browntowndev.enclave.domain.model.media.VisualGenerationSettings
import com.browntowndev.enclave.domain.model.media.withClampedGenerationCount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.Base64
import javax.inject.Inject

/** Prompt/model/credential identity for one Fal image request (ENC-936 grouping). */
private data class FalModelIdentity(
    val prompt: String,
    val vaultCredentialId: String?,
    val modelId: String,
)

/** Settings already resolved for one Fal image request (ENC-936 grouping). */
private data class FalResolvedSettings(
    val settings: GenerationSettings,
    val visualSettings: VisualGenerationSettings,
    val generationCount: Int,
)

/** Optional reference image, edit-support flag, and schema field for one Fal request (ENC-936 grouping). */
private class FalReferenceImage(
    val bytes: ByteArray?,
    val supported: Boolean,
    val field: ReferenceImageField?,
)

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
        // ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        open suspend fun generateImage(
            prompt: String,
            vaultCredentialId: String?,
            modelId: String,
            settings: GenerationSettings,
            referenceImage: ByteArray? = null,
            supportsEdit: Boolean = false,
            referenceImageField: ReferenceImageField? = null,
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
                                    model =
                                        FalModelIdentity(
                                            prompt = prompt,
                                            vaultCredentialId = vaultCredentialId,
                                            modelId = modelId,
                                        ),
                                    resolved =
                                        FalResolvedSettings(
                                            settings = settings,
                                            visualSettings = visualSettings,
                                            generationCount = generationCount,
                                        ),
                                    reference =
                                        FalReferenceImage(
                                            bytes = referenceImage,
                                            supported = supportsEdit,
                                            field = referenceImageField,
                                        ),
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
            model: FalModelIdentity,
            resolved: FalResolvedSettings,
            reference: FalReferenceImage,
        ) = buildJsonObject {
            put("model", model.modelId)
            put("prompt", model.prompt)
            put("num_images", resolved.generationCount)
            put("aspect_ratio", resolved.visualSettings.aspectRatio.ratio)
            put("output_format", "png")
            (resolved.settings as? ImageGenerationSettings)
                ?.imageResolution
                ?.takeIf { it.isNotBlank() }
                ?.let { put("resolution", it) }
            putReferenceImage(reference)
            model.vaultCredentialId?.takeIf { it.isNotBlank() }?.let { put("credentialId", it) }
        }

        /**
         * ENC-950 / ENC-1027: the reference-image wire shape comes from the
         * model schema descriptor ([ReferenceImageField]) produced live by
         * `providedFalModelCatalog`, never the model id. Without a descriptor
         * (e.g. a transient schema lookup failure or an uncatalogued manual
         * model id), the fal queue flat `image_url` convention applies as a
         * warned degradation fallback (logged in `ImageGenerationPortImpl`).
         */
        private fun kotlinx.serialization.json.JsonObjectBuilder.putReferenceImage(
            reference: FalReferenceImage,
        ) {
            val bytes = reference.bytes
            if (bytes == null || !reference.supported) return
            val dataUri = "data:image/png;base64,${Base64.getEncoder().encodeToString(bytes)}"
            val field = reference.field
            when {
                field != null && field.isArray ->
                    putJsonArray(field.name) {
                        if (field.nestedUrlObject) {
                            addJsonObject { put("url", dataUri) }
                        } else {
                            add(dataUri)
                        }
                    }
                field != null && field.nestedUrlObject ->
                    putJsonObject(field.name) { put("url", dataUri) }
                else ->
                    put(field?.name ?: DEFAULT_REFERENCE_IMAGE_FIELD, dataUri)
            }
        }

        private companion object {
            const val DEFAULT_REFERENCE_IMAGE_FIELD = "image_url"
        }
    }
