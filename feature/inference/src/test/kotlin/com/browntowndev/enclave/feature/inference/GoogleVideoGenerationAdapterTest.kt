@file:Suppress("ForbiddenMockKInTests") // MockK only for the raw google-genai SDK surface (Client/Models/Operations) that this adapter wraps.

package com.browntowndev.enclave.feature.inference

import com.browntowndev.enclave.domain.model.media.AspectRatio
import com.browntowndev.enclave.domain.model.media.VideoGenerationSettings
import com.browntowndev.enclave.feature.inference.media.GoogleVideoGenerationAdapter
import com.google.genai.Client
import com.google.genai.types.*
import io.mockk.*
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GoogleVideoGenerationAdapterTest {
    private val clientProvider = FakeGoogleGenAiClientProviderPort()
    private val okHttpClient = OkHttpClient()

    @Test
    fun testAdapterCreation() {
        val adapter = GoogleVideoGenerationAdapter(okHttpClient, clientProvider, 0L)
        assertNotNull(adapter)
    }

    @Test
    fun generateVideo_success_callsSdkGenerateVideos() =
        runTest {
            var capturedConfig: GenerateVideosConfig? = null
            val mockClient = spyk(Client.builder().apiKey("key").build())

            // The adapter introspects the operation graph reflectively; the SDK's
            // real AutoValue implementations are package-private and reflective
            // invoke on them throws IllegalAccessException, so the operation
            // graph stays MockK (raw SDK surface) as in the original test.
            val video = mockk<Video>()
            every { video.uri() } returns java.util.Optional.of("https://video-uri")

            val genVideo = mockk<GeneratedVideo>()
            every { genVideo.video() } returns java.util.Optional.of(video)

            val adapter =
                object : GoogleVideoGenerationAdapter(okHttpClient, clientProvider, 0L) {
                    override fun generateVideos(
                        client: Client,
                        modelId: String,
                        source: GenerateVideosSource,
                        config: GenerateVideosConfig,
                    ): GenerateVideosOperation {
                        capturedConfig = config

                        val finishedOp = mockk<GenerateVideosOperation>()
                        every { finishedOp.name() } returns java.util.Optional.of("operation-name")
                        every { finishedOp.done() } returns java.util.Optional.of(true)
                        every { finishedOp.response() } returns
                            java.util.Optional.of(
                                GenerateVideosResponse
                                    .builder()
                                    .generatedVideos(listOf(genVideo))
                                    .build(),
                            )
                        every { finishedOp.error() } returns java.util.Optional.empty()

                        return finishedOp
                    }

                    override suspend fun downloadVideo(
                        url: String,
                        apiKey: String,
                    ): ByteArray = "video-data".toByteArray()
                }
            clientProvider.client = mockClient

            val mockModels = mockk<com.google.genai.Models>(relaxed = true)
            val modelsField = mockClient.javaClass.getDeclaredField("models")
            modelsField.isAccessible = true
            modelsField.set(mockClient, mockModels)

            val opsField = mockClient.javaClass.getDeclaredField("operations")
            opsField.isAccessible = true
            val mockOps = mockk<com.google.genai.Operations>(relaxed = true)
            opsField.set(mockClient, mockOps)

            // Ensure getVideosOperation returns the finished operation when polled
            every { mockOps.getVideosOperation(any(), any()) } answers { firstArg() }

            val result =
                adapter.generateVideo(
                    prompt = "cinematic sunset",
                    apiKey = "key",
                    modelId = "veo-3.1-generate-preview",
                    baseUrl = null,
                    settings =
                        VideoGenerationSettings(
                            aspectRatio = AspectRatio.SIXTEEN_NINE,
                            videoDuration = 10,
                            videoResolution = "1080p",
                        ),
                )

            assertTrue(result.isSuccess)
            assertArrayEquals("video-data".toByteArray(), result.getOrThrow())
            assertEquals("16:9", capturedConfig!!.aspectRatio().get())
            assertEquals(10, capturedConfig!!.durationSeconds().get())
        }

    @Test
    fun downloadVideo_crossHostRedirectStripsGoogleApiKey() =
        runTest {
            val recordedRequests = mutableListOf<Request>()
            val client =
                OkHttpClient
                    .Builder()
                    .followRedirects(true)
                    .followSslRedirects(true)
                    .addInterceptor(
                        Interceptor { chain ->
                            val req = chain.request()
                            recordedRequests += req
                            if (req.url.host == "generativelanguage.googleapis.com") {
                                Response
                                    .Builder()
                                    .request(req)
                                    .protocol(Protocol.HTTP_1_1)
                                    .code(302)
                                    .message("Found")
                                    .header("Location", "https://storage.googleapis.com/bucket/video.mp4")
                                    .body(ByteArray(0).toResponseBody(null))
                                    .build()
                            } else {
                                Response
                                    .Builder()
                                    .request(req)
                                    .protocol(Protocol.HTTP_1_1)
                                    .code(200)
                                    .message("OK")
                                    .body("mp4-bytes".toByteArray().toResponseBody("video/mp4".toMediaType()))
                                    .build()
                            }
                        },
                    ).build()
            val adapter = TestableDownloadAdapter(client, clientProvider)

            val bytes =
                adapter.download(
                    url = "https://generativelanguage.googleapis.com/v1beta/files/vid:download",
                    apiKey = "secret-google-key",
                )

            assertArrayEquals("mp4-bytes".toByteArray(), bytes)
            assertEquals(2, recordedRequests.size)
            assertEquals("secret-google-key", recordedRequests[0].header("x-goog-api-key"))
            assertNull(recordedRequests[1].header("x-goog-api-key"))
        }

    @Test
    fun downloadVideo_sameOriginRedirectPreservesKeyAndRejectsInsecureUrls() =
        runTest {
            val recordedRequests = mutableListOf<Request>()
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor(
                        Interceptor { chain ->
                            val req = chain.request()
                            recordedRequests += req
                            when (req.url.encodedPath) {
                                "/redirect-same" ->
                                    Response
                                        .Builder()
                                        .request(req)
                                        .protocol(Protocol.HTTP_1_1)
                                        .code(302)
                                        .message("Found")
                                        .header("Location", "/final")
                                        .body(ByteArray(0).toResponseBody(null))
                                        .build()
                                "/downgrade" ->
                                    Response
                                        .Builder()
                                        .request(req)
                                        .protocol(Protocol.HTTP_1_1)
                                        .code(302)
                                        .message("Found")
                                        .header("Location", "http://storage.googleapis.com/video.mp4")
                                        .body(ByteArray(0).toResponseBody(null))
                                        .build()
                                else ->
                                    Response
                                        .Builder()
                                        .request(req)
                                        .protocol(Protocol.HTTP_1_1)
                                        .code(200)
                                        .message("OK")
                                        .body("ok".toByteArray().toResponseBody("video/mp4".toMediaType()))
                                        .build()
                            }
                        },
                    ).build()
            val adapter = TestableDownloadAdapter(client, clientProvider)

            val bytes = adapter.download("https://generativelanguage.googleapis.com/redirect-same", "secret-google-key")
            assertArrayEquals("ok".toByteArray(), bytes)
            assertEquals("secret-google-key", recordedRequests[1].header("x-goog-api-key"))

            try {
                adapter.download("http://generativelanguage.googleapis.com/video.mp4", "secret-google-key")
                fail("Expected IllegalArgumentException for http:// video URL")
            } catch (_: IllegalArgumentException) {
            }

            try {
                adapter.download("https://generativelanguage.googleapis.com/downgrade", "secret-google-key")
                fail("Expected IllegalStateException when SafeRedirectInterceptor refuses HTTPS->HTTP redirect")
            } catch (e: IllegalStateException) {
                assertTrue(e.message?.contains("302") == true)
            }
            assertTrue(recordedRequests.all { it.url.isHttps })
        }

    private class TestableDownloadAdapter(
        okHttpClient: OkHttpClient,
        clientProvider: FakeGoogleGenAiClientProviderPort,
    ) : GoogleVideoGenerationAdapter(okHttpClient, clientProvider, 0L) {
        suspend fun download(
            url: String,
            apiKey: String,
        ): ByteArray = downloadVideo(url, apiKey)
    }
}
