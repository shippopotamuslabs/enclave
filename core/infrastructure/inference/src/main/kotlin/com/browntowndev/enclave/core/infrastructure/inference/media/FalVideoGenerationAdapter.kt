package com.browntowndev.enclave.core.infrastructure.inference.media

import com.browntowndev.enclave.application.port.inference.PROVIDED_VIDEO_GENERATION_FUNCTION
import com.browntowndev.enclave.core.infrastructure.inference.fal.FalMediaResponseDiagnostics
import com.browntowndev.enclave.core.infrastructure.inference.fal.FalService
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import com.browntowndev.enclave.domain.model.media.VideoGenerationSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Base64
import javax.inject.Inject

/**
 * fal video generation through the `providedVideoGeneration` function
 * (ENC-1164/1165). The function runs the fal queue server-side and
 * returns the final fal result JSON, parsed here with the same
 * [FalService] media-URL extraction the direct queue path used.
 * [vaultCredentialId] is non-null only when the media asset's credential
 * is vaulted; null runs the Provided (allowlisted, metered) branch.
 */
open class FalVideoGenerationAdapter
    @Inject
    constructor(
        private val falService: FalService,
        private val providedMediaClient: ProvidedMediaClient,
    ) {
        // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        open suspend fun generateVideo(
            prompt: String,
            vaultCredentialId: String?,
            modelId: String,
            settings: GenerationSettings,
            referenceImage: ByteArray? = null,
            supportsImageToVideo: Boolean = false,
        ): Result<ByteArray> =
            withContext(Dispatchers.IO) {
                try {
                    require(settings is VideoGenerationSettings) {
                        "Settings must be VideoGenerationSettings"
                    }
                    val videoSettings = settings
                    require(!supportsImageToVideo || referenceImage != null) {
                        "Model '$modelId' requires a reference image but none was provided."
                    }
                    val result =
                        providedMediaClient.postResult(
                            functionName = PROVIDED_VIDEO_GENERATION_FUNCTION,
                            body =
                                buildJsonObject {
                                    put("model", modelId)
                                    put("prompt", prompt)
                                    put("duration", videoSettings.falDurationValue())
                                    put("aspect_ratio", videoSettings.aspectRatio.ratio)
                                    put("resolution", videoSettings.falResolution())
                                    if (referenceImage != null && supportsImageToVideo) {
                                        put("image_url", "data:image/png;base64,${Base64.getEncoder().encodeToString(referenceImage)}")
                                    }
                                    vaultCredentialId?.takeIf { it.isNotBlank() }?.let { put("credentialId", it) }
                                },
                        )
                    FalMediaResponseDiagnostics.extractPayloadErrorMessage(result)?.let { message ->
                        throw IllegalStateException("fal video generation failed: $message")
                    }
                    val videoUrl =
                        falService.primaryVideoUrls(result, null).firstOrNull()
                            ?: falService.primaryMediaUrls(result, null).firstOrNull()
                            ?: falService.mediaUrls(result, null).firstOrNull()
                            ?: throwNoVideoUrl(modelId = modelId, payload = result)
                    Result.success(falService.resolveMediaBytes(videoUrl))
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (throwable: Throwable) {
                    Result.failure(throwable)
                }
            }

        private companion object {
            private val FAL_VIDEO_RESOLUTIONS = setOf("720p", "1080p", "4k")

            private fun VideoGenerationSettings.falResolution(): String = videoResolution.takeIf { it in FAL_VIDEO_RESOLUTIONS } ?: "1080p"

            /** Fal video models often use string duration enums (e.g. Seedance `"6"`, `"auto"`). */
            private fun VideoGenerationSettings.falDurationValue(): String = apiDuration ?: videoDuration.toString()

            private fun throwNoVideoUrl(
                modelId: String,
                payload: kotlinx.serialization.json.JsonObject,
            ): Nothing =
                throw IllegalStateException(
                    FalMediaResponseDiagnostics.buildVideoUrlMissingMessage(
                        modelId = modelId,
                        payload = payload,
                    ),
                )
        }
    }
