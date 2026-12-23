package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.infrastructure.inference.fal.FalService
import com.browntowndev.enclave.core.infrastructure.inference.media.FalVideoGenerationAdapter
import com.browntowndev.enclave.domain.model.media.VideoGenerationSettings
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

class FalVideoGenerationAdapterTest {
    private val falService = SequencedFalService()
    private val providedMediaClient = FakeProvidedMediaClient()
    private val adapter =
        FalVideoGenerationAdapter(
            falService = falService,
            providedMediaClient = providedMediaClient,
        )

    @Test
    fun generateVideo_happyHorseNestedVideoObject_extractsUrlWithRealFalService() =
        runTest {
            val realFalService = FalService(OkHttpClient())
            val happyHorseResult =
                Json
                    .parseToJsonElement(
                        """
                        {
                          "video": {
                            "url": "https://cdn.test/happy-horse.mp4",
                            "content_type": "video/mp4"
                          },
                          "seed": 42
                        }
                        """.trimIndent(),
                    ).jsonObject
            assertEquals(
                listOf("https://cdn.test/happy-horse.mp4"),
                realFalService.primaryMediaUrls(happyHorseResult),
            )
        }

    @Test
    fun generateVideo_completed_downloadsResultUrl() =
        runTest {
            providedMediaClient.result = buildJsonObject { put("video_url", "https://cdn.test/video.mp4") }
            falService.resolveMediaBytesResult = "mp4".toByteArray()

            val result =
                adapter.generateVideo(
                    prompt = "animate",
                    vaultCredentialId = null,
                    modelId = "fal-ai/video",
                    settings = VideoGenerationSettings(),
                )

            assertTrue(result.isSuccess)
            assertArrayEquals("mp4".toByteArray(), result.getOrThrow())
            val call = providedMediaClient.calls.single()
            assertEquals("providedVideoGeneration", call.functionName)
            assertNull(call.body["credentialId"])
        }

    @Test
    fun generateVideo_vaulted_includesCredentialIdInRequestBody() =
        runTest {
            providedMediaClient.result = buildJsonObject { put("video_url", "https://cdn.test/video.mp4") }
            falService.resolveMediaBytesResult = "mp4".toByteArray()

            adapter.generateVideo(
                prompt = "animate",
                vaultCredentialId = "cred-7",
                modelId = "fal-ai/video",
                settings = VideoGenerationSettings(),
            )

            assertEquals(
                "cred-7",
                providedMediaClient.calls
                    .single()
                    .body["credentialId"]
                    ?.jsonPrimitive
                    ?.content,
            )
        }

    @Test
    fun generateVideo_resultWithErrorDetail_returnsFailureWithDetail() =
        runTest {
            providedMediaClient.result =
                buildJsonObject {
                    put("error", "content policy violation")
                }

            val result =
                adapter.generateVideo(
                    prompt = "animate",
                    vaultCredentialId = null,
                    modelId = "fal-ai/video",
                    settings = VideoGenerationSettings(),
                )

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message?.contains("content policy violation") == true)
        }

    @Test
    fun generateVideo_noVideoUrl_returnsFailure() =
        runTest {
            providedMediaClient.result = buildJsonObject { put("seed", 42) }

            val result =
                adapter.generateVideo(
                    prompt = "animate",
                    vaultCredentialId = null,
                    modelId = "fal-ai/video",
                    settings = VideoGenerationSettings(),
                )

            assertTrue(result.isFailure)
        }

    @Test
    fun generateVideo_imageToVideoWithoutReferenceImage_returnsFailure() =
        runTest {
            val result =
                adapter.generateVideo(
                    prompt = "animate",
                    vaultCredentialId = null,
                    modelId = "fal-ai/video",
                    settings = VideoGenerationSettings(),
                    referenceImage = null,
                    supportsImageToVideo = true,
                )

            assertTrue(result.isFailure)
            assertTrue(providedMediaClient.calls.isEmpty())
        }

    @Test
    fun generateVideo_imageToVideo_includesImageUrlDataUri() =
        runTest {
            providedMediaClient.result = buildJsonObject { put("video_url", "https://cdn.test/video.mp4") }
            falService.resolveMediaBytesResult = "mp4".toByteArray()
            val reference = "png".toByteArray()

            val result =
                adapter.generateVideo(
                    prompt = "animate",
                    vaultCredentialId = null,
                    modelId = "fal-ai/video",
                    settings = VideoGenerationSettings(),
                    referenceImage = reference,
                    supportsImageToVideo = true,
                )

            assertTrue(result.isSuccess)
            val expected = "data:image/png;base64,${Base64.getEncoder().encodeToString(reference)}"
            assertEquals(
                expected,
                providedMediaClient.calls
                    .single()
                    .body["image_url"]
                    ?.jsonPrimitive
                    ?.content,
            )
        }

    @Test
    fun generateVideo_clientFailure_returnsFailure() =
        runTest {
            providedMediaClient.failure = IllegalStateException("Media generation failed (rate_limited): slow down")

            val result =
                adapter.generateVideo(
                    prompt = "animate",
                    vaultCredentialId = null,
                    modelId = "fal-ai/video",
                    settings = VideoGenerationSettings(),
                )

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message?.contains("rate_limited") == true)
        }
}
