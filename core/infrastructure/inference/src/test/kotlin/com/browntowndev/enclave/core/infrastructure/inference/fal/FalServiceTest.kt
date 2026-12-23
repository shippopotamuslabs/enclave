@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@file:Suppress("ForbiddenMockKInTests")

// MockK is retained only for the third-party okhttp3 Call/OkHttpClient boundary; FalService itself is the class under test.

package com.browntowndev.enclave.core.infrastructure.inference.fal

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.Base64

class FalServiceTest {
    private val okHttpClient = mockk<OkHttpClient>()
    private val service = FalService(okHttpClient)

    @Test
    fun runSync_usesFalKeyAuthorizationAndSyncEndpoint() =
        runTest {
            val requests = mutableListOf<Request>()
            everyResponses(
                requests = requests,
                jsonResponse("""{"images":[{"url":"https://cdn.test/image.png"}]}"""),
            )

            val response = service.runSync(" fal-key ", "fal-ai/test-model", kotlinx.serialization.json.buildJsonObject {}, null)

            assertEquals("https://fal.run/fal-ai/test-model", requests.single().url.toString())
            assertEquals("Key fal-key", requests.single().header("Authorization"))
            assertEquals(listOf("https://cdn.test/image.png"), service.mediaUrls(response))
        }

    @Test
    fun downloadBytes_returnsResponseBytes() =
        runTest {
            everyResponses(requests = mutableListOf(), bytesResponse("media".toByteArray()))

            assertEquals("media", service.downloadBytes("https://cdn.test/media.mp3").decodeToString())
        }

    @Test
    fun resolveMediaBytes_decodesDataUris() =
        runTest {
            val bytes = "media".toByteArray()
            val dataUri = "data:audio/mpeg;base64,${Base64.getEncoder().encodeToString(bytes)}"

            assertEquals("media", service.resolveMediaBytes(dataUri).decodeToString())
        }

    @Test
    fun runSync_httpErrorIncludesStatusAndBody() =
        runTest {
            everyResponses(
                requests = mutableListOf(),
                jsonResponse("""{"error":"bad key"}""", code = 401),
            )

            val thrown =
                assertSuspendThrows<IllegalStateException> {
                    service.runSync("key", "fal-ai/test-model", kotlinx.serialization.json.buildJsonObject {}, null)
                }

            assertEquals("fal sync request failed: 401 bad key", thrown.message)
        }

    @Test
    fun mediaUrls_prioritizesPrimaryMediaUrlsAndDeprioritizesPreviews() {
        val response =
            Json
                .parseToJsonElement(
                    """
                    {
                      "images": [
                        {
                          "url": "https://cdn.test/image.png",
                          "preview_url": "https://cdn.test/preview.png"
                        }
                      ],
                      "audio_url": "data:audio/mpeg;base64,bXAz",
                      "nested": {
                        "video_url": "https://cdn.test/image.png"
                      },
                      "ignored": "https://cdn.test/not-a-url-key"
                    }
                    """.trimIndent(),
                ).jsonObject

        assertEquals(
            listOf(
                "https://cdn.test/image.png",
                "data:audio/mpeg;base64,bXAz",
                "https://cdn.test/preview.png",
            ),
            service.mediaUrls(response),
        )
    }

    @Test
    fun primaryMediaUrls_excludesPreviewAndReturnsOnlyPrimaryUrls() {
        val response =
            Json
                .parseToJsonElement(
                    """
                    {
                      "video_url": "https://cdn.test/video.mp4",
                      "preview_url": "https://cdn.test/preview.jpg",
                      "thumbnail_url": "https://cdn.test/thumb.jpg",
                      "audio_url": "https://cdn.test/audio.mp3"
                    }
                    """.trimIndent(),
                ).jsonObject

        assertEquals(
            listOf("https://cdn.test/video.mp4", "https://cdn.test/audio.mp3"),
            service.primaryMediaUrls(response),
        )
    }

    @Test
    fun primaryMediaUrls_previewOnlyResponse_returnsEmpty() {
        val response =
            Json
                .parseToJsonElement(
                    """{"preview_url": "https://cdn.test/preview.jpg", "thumbnail_url": "https://cdn.test/thumb.jpg"}""",
                ).jsonObject

        assertTrue(service.primaryMediaUrls(response).isEmpty())
    }

    @Test
    fun mediaUrls_extractsVideoUrlFromDataWrapper() {
        val response =
            Json
                .parseToJsonElement(
                    """
                    {
                      "data": {
                        "video": {
                          "url": "https://cdn.test/wrapped-video.mp4"
                        },
                        "seed": 7
                      }
                    }
                    """.trimIndent(),
                ).jsonObject

        assertEquals(listOf("https://cdn.test/wrapped-video.mp4"), service.primaryMediaUrls(response))
    }

    @Test
    fun mediaUrls_extractsVideoWhenUrlIsDirectString() {
        val response =
            Json
                .parseToJsonElement(
                    """{"video": "https://cdn.test/direct-video.mp4", "seed": 3}""",
                ).jsonObject

        assertEquals(listOf("https://cdn.test/direct-video.mp4"), service.primaryMediaUrls(response))
    }

    @Test
    fun mediaUrls_extractsNestedHappyHorseVideoObject() {
        val response =
            Json
                .parseToJsonElement(
                    """
                    {
                      "video": {
                        "url": "https://cdn.test/happy-horse.mp4",
                        "content_type": "video/mp4",
                        "file_name": "output.mp4"
                      },
                      "seed": 42
                    }
                    """.trimIndent(),
                ).jsonObject

        assertEquals(listOf("https://cdn.test/happy-horse.mp4"), service.primaryMediaUrls(response))
        assertEquals(listOf("https://cdn.test/happy-horse.mp4"), service.mediaUrls(response))
    }

    @Test
    fun primaryVideoUrls_seedanceShape_prefersVideoOverEchoedImageUrl() {
        val response =
            Json
                .parseToJsonElement(
                    """
                    {
                      "image_url": "https://cdn.test/input.jpg",
                      "video": {
                        "url": "https://cdn.test/seedance-output.mp4",
                        "content_type": "video/mp4"
                      },
                      "seed": 42
                    }
                    """.trimIndent(),
                ).jsonObject

        assertEquals(listOf("https://cdn.test/seedance-output.mp4"), service.primaryVideoUrls(response))
    }

    @Test
    fun mediaUrls_ignoresQueueControlUrls() {
        val response =
            Json
                .parseToJsonElement(
                    """
                    {
                      "response_url": "https://queue.test/result",
                      "status_url": "https://queue.test/status",
                      "cancel_url": "https://queue.test/cancel",
                      "video_url": "https://cdn.test/video.mp4"
                    }
                    """.trimIndent(),
                ).jsonObject

        assertEquals(listOf("https://cdn.test/video.mp4"), service.mediaUrls(response))
    }

    @Test
    fun resolveMediaBytes_invalidDataUri_throwsException() =
        runTest {
            assertSuspendThrows<IllegalStateException> {
                service.resolveMediaBytes("data:image/png;base64") // missing comma
            }
            assertSuspendThrows<IllegalStateException> {
                service.resolveMediaBytes("data:image/png;base64,") // empty payload
            }
            assertSuspendThrows<IllegalStateException> {
                service.resolveMediaBytes("data:image/png;base64,invalid@@base64!!") // invalid base64
            }
        }

    @Test
    fun resolveMediaBytes_emptyBase64Decode_throwsException() =
        runTest {
            val emptyBase64 = Base64.getEncoder().encodeToString(ByteArray(0))
            assertSuspendThrows<IllegalStateException> {
                service.resolveMediaBytes("data:image/png;base64,$emptyBase64")
            }
        }

    @Test
    fun downloadBytes_withApiKey_omitsAuthorizationHeader() =
        runTest {
            val requests = mutableListOf<Request>()
            everyResponses(requests = requests, bytesResponse("media".toByteArray()))

            service.downloadBytes("https://cdn.test/media.mp3", apiKey = "my-key")

            assertEquals("https://cdn.test/media.mp3", requests.single().url.toString())
            assertNull(requests.single().header("Authorization"))
        }

    @Test
    fun resolveMediaBytes_withApiKey_omitsAuthorizationHeaderAndRejectsHttp() =
        runTest {
            val requests = mutableListOf<Request>()
            everyResponses(requests = requests, bytesResponse("media".toByteArray()))

            service.resolveMediaBytes("//cdn.test/media.png", apiKey = "my-key")

            assertEquals("https://cdn.test/media.png", requests.single().url.toString())
            assertNull(requests.single().header("Authorization"))
            assertSuspendThrows<IllegalArgumentException> {
                service.resolveMediaBytes("http://cdn.test/media.png", apiKey = "my-key")
            }
        }

    @Test
    fun runSync_malformedJsonResponse_includesFailurePrefixInException() =
        runTest {
            everyResponses(
                requests = mutableListOf(),
                jsonResponse("not-json-at-all"),
            )

            val thrown =
                assertSuspendThrows<IllegalStateException> {
                    service.runSync("key", "fal-ai/test-model", kotlinx.serialization.json.buildJsonObject {}, null)
                }

            assertTrue(thrown.message?.contains("fal sync request failed") == true)
        }

    @Test
    fun syncBaseUrl_falRunInput_usedDirectlyForSync() =
        runTest {
            val requests = mutableListOf<Request>()
            everyResponses(requests = requests, jsonResponse("""{"images":[]}"""))

            service.runSync("key", "fal-ai/test", kotlinx.serialization.json.buildJsonObject {}, "https://fal.run")

            assertEquals("https://fal.run/fal-ai/test", requests.single().url.toString())
        }

    @Test
    @Tag("characterization")
    fun downloadBytes_retriesExhaustedOnRepeated429_throwsLastErrorAfterThreeAttempts() =
        runTest {
            val requests = mutableListOf<Request>()
            everyResponses(
                requests = requests,
                bytesResponse(byteArrayOf(1), code = 429),
                bytesResponse(byteArrayOf(1), code = 429),
                bytesResponse(byteArrayOf(1), code = 429),
            )

            val thrown = assertSuspendThrows<IllegalStateException> { service.downloadBytes("https://cdn.test/media.mp3") }

            assertEquals("fal media download failed: 429", thrown.message)
            assertEquals(3, requests.size)
            assertEquals(3_000L, testScheduler.currentTime)
        }

    @Test
    @Tag("characterization")
    fun downloadBytes_nonRetryableError_doesNotRetry() =
        runTest {
            val requests = mutableListOf<Request>()
            everyResponses(requests = requests, bytesResponse(byteArrayOf(1), code = 404))

            val thrown = assertSuspendThrows<IllegalStateException> { service.downloadBytes("https://cdn.test/media.mp3") }

            assertEquals("fal media download failed: 404", thrown.message)
            assertEquals(1, requests.size)
            assertEquals(0L, testScheduler.currentTime)
        }

    @Test
    @Tag("characterization")
    fun downloadBytes_backoffSequence_waitsOneSecondThenTwoBeforeThirdAttempt() =
        runTest {
            val requests = mutableListOf<Request>()
            val callTimes = mutableListOf<Long>()
            everyResponses(
                requests,
                bytesResponse(byteArrayOf(1), code = 429),
                bytesResponse(byteArrayOf(1), code = 503),
                bytesResponse("ok".encodeToByteArray()),
                callTimes = callTimes,
                currentTimeMillis = { testScheduler.currentTime },
            )

            val body = service.downloadBytes("https://cdn.test/media.mp3")

            assertEquals("ok", body.decodeToString())
            assertEquals(3, requests.size)
            assertEquals(listOf(0L, 1_000L, 3_000L), callTimes)
        }

    @Test
    fun downloadBytes_cancellationDuringBackoff_stopsFurtherAttempts() =
        runTest {
            val requests = mutableListOf<Request>()
            everyResponses(requests = requests, bytesResponse(byteArrayOf(1), code = 429))

            val job =
                launch {
                    service.downloadBytes("https://cdn.test/media.mp3")
                }
            runCurrent()
            assertEquals(1, requests.size)

            job.cancel()
            testScheduler.advanceUntilIdle()

            assertEquals(1, requests.size)
            assertTrue(job.isCancelled)
        }

    private suspend inline fun <reified T : Throwable> assertSuspendThrows(noinline block: suspend () -> Unit): T {
        try {
            block()
        } catch (thrown: Throwable) {
            if (thrown is T) return thrown
            throw thrown
        }
        throw AssertionError("expected ${T::class.java.simpleName}")
    }

    private fun everyResponses(
        requests: MutableList<Request>,
        vararg responses: Response,
        callTimes: MutableList<Long>? = null,
        currentTimeMillis: (() -> Long)? = null,
    ) {
        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } answers {
            requests += firstArg<Request>()
            if (callTimes != null && currentTimeMillis != null) {
                callTimes += currentTimeMillis()
            }
            call
        }
        every { call.execute() } returnsMany responses.toList()
    }

    private fun jsonResponse(
        body: String,
        code: Int = 200,
    ): Response =
        Response
            .Builder()
            .request(Request.Builder().url("https://example.test").build())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("OK")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    private fun bytesResponse(
        body: ByteArray,
        code: Int = 200,
    ): Response =
        Response
            .Builder()
            .request(Request.Builder().url("https://example.test").build())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("OK")
            .body(body.toResponseBody("application/octet-stream".toMediaType()))
            .build()
}
