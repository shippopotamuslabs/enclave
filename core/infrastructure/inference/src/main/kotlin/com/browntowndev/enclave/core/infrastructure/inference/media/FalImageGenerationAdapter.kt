package com.browntowndev.enclave.core.infrastructure.inference.media

import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.VisualGenerationSettings
import com.browntowndev.enclave.domain.model.media.withClampedGenerationCount
import com.browntowndev.enclave.core.infrastructure.inference.fal.FalOutputSchemaResolver
import com.browntowndev.enclave.core.infrastructure.inference.fal.FalQueuePoller
import com.browntowndev.enclave.core.infrastructure.inference.fal.FalService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.Base64
import javax.inject.Inject

open class FalImageGenerationAdapter(
    private val falService: FalService,
    private val outputSchemaResolver: FalOutputSchemaResolver,
    private val pollDelayMillis: Long,
    private val loggingPort: LoggingPort,
) {
    @Inject
    constructor(
        falService: FalService,
        outputSchemaResolver: FalOutputSchemaResolver,
        loggingPort: LoggingPort,
    ) : this(falService, outputSchemaResolver, DEFAULT_POLL_DELAY_MILLIS, loggingPort)

    open suspend fun generateImage(
        prompt: String,
        apiKey: String,
        modelId: String,
        baseUrl: String?,
        settings: GenerationSettings,
        referenceImage: ByteArray? = null,
        supportsEdit: Boolean = false,
    ): Result<List<ByteArray>> =
        withContext(Dispatchers.IO) {
            try {
                val visualSettings = requireVisualGenerationSettings(settings)
                val generationCount = resolveGenerationCount(settings)
                val request =
                    falService.submitQueue(
                        apiKey = apiKey,
                        modelId = modelId,
                        baseUrl = baseUrl,
                        body =
                            buildFalImageRequestBody(
                                prompt = prompt,
                                generationCount = generationCount,
                                visualSettings = visualSettings,
                                settings = settings,
                                referenceImage = referenceImage,
                                supportsEdit = supportsEdit,
                                modelId = modelId,
                            ),
                    )
                val outputSchema = outputSchemaResolver.resolve(modelId = modelId, apiKey = apiKey, baseUrl = baseUrl)
                val poller = FalQueuePoller(falService, pollDelayMillis, "fal image generation", loggingPort)
                val result = poller.pollUntilComplete(apiKey = apiKey, request = request)
                val urls =
                    falService.primaryMediaUrls(result, outputSchema).ifEmpty {
                        falService.mediaUrls(result, outputSchema)
                    }
                requireRequestedImageUrls(urls = urls, generationCount = generationCount)
                Result.success(
                    downloadRequestedImages(
                        urls = urls,
                        generationCount = generationCount,
                        apiKey = apiKey,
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

    private fun buildFalImageRequestBody(
        prompt: String,
        generationCount: Int,
        visualSettings: VisualGenerationSettings,
        settings: GenerationSettings,
        referenceImage: ByteArray?,
        supportsEdit: Boolean,
        modelId: String,
    ): JsonObject =
        buildJsonObject {
            put("prompt", prompt)
            put("num_images", generationCount)
            put("aspect_ratio", visualSettings.aspectRatio.ratio)
            put("output_format", "png")
            (settings as? ImageGenerationSettings)
                ?.imageResolution
                ?.takeIf { it.isNotBlank() }
                ?.let { put("resolution", it) }
            if (referenceImage != null && supportsEdit) {
                putReferenceImageDataUri(modelId = modelId, referenceImage = referenceImage)
            }
        }

    private fun JsonObjectBuilder.putReferenceImageDataUri(
        modelId: String,
        referenceImage: ByteArray,
    ) {
        val dataUri = "data:image/png;base64,${Base64.getEncoder().encodeToString(referenceImage)}"
        if (modelId.contains("kontext", ignoreCase = true)) {
            put("image_url", dataUri)
        } else {
            putJsonObject("image") { put("url", dataUri) }
        }
    }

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
        apiKey: String,
    ): List<ByteArray> =
        buildList {
            for (url in urls.take(generationCount)) {
                add(falService.resolveMediaBytes(url, apiKey))
            }
        }

    private companion object {
        private const val DEFAULT_POLL_DELAY_MILLIS = 2_000L
    }
}
