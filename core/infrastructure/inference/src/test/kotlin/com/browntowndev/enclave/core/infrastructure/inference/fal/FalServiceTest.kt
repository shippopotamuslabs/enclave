@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@file:Suppress("ForbiddenMockKInTests")

// MockK is retained only for the third-party okhttp3 Call/OkHttpClient boundary; FalService itself is the class under test.
package com.browntowndev.enclave.core.infrastructure.inference.fal

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.Base64

class FalServiceTest {
    private val okHttpClient = mockk<OkHttpClient>()
    private val service = FalService(okHttpClient)

    @Test
    fun runSync_usesFalKeyAuthorizationAndSyncEndpoint() = runBlocking {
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
    fun submitQueue_parsesQueueUrlsAndUsesQueueEndpoint() = runBlocking {
        val requests = mutableListOf<Request>()
        everyResponses(
            requests = requests,
            jsonResponse(
                """
                {
                  "request_id": "request-1",
                  "status_url": "https://queue.fal.run/status/request-1",
                  "response_url": "https://queue.fal.run/result/request-1",
                  "cancel_url": "https://queue.fal.run/cancel/request-1"
                }
                """.trimIndent(),
            ),
        )

        val request = service.submitQueue("key", "fal-ai/video", kotlinx.serialization.json.buildJsonObject {}, null)

        assertEquals("https://queue.fal.run/fal-ai/video", requests.single().url.toString())
        assertEquals("request-1", request.requestId)
        assertEquals("https://queue.fal.run/status/request-1", request.statusUrl)
        assertEquals("https://queue.fal.run/result/request-1", request.responseUrl)
        assertEquals("https://queue.fal.run/cancel/request-1", request.cancelUrl)
    }

    @Test
    fun downloadBytes_returnsResponseBytes() = runBlocking {
        everyResponses(requests = mutableListOf(), bytesResponse("media".toByteArray()))

        assertEquals("media", service.downloadBytes("https://cdn.test/media.mp3").decodeToString())
    }

    @Test
    fun resolveMediaBytes_decodesDataUris() = runBlocking {
        val bytes = "media".toByteArray()
        val dataUri = "data:audio/mpeg;base64,${Base64.getEncoder().encodeToString(bytes)}"

        assertEquals("media", service.resolveMediaBytes(dataUri).decodeToString())
    }

    @Test
    fun status_usesFalKeyAuthorizationAndQueueStatusFallback() = runBlocking {
        val requests = mutableListOf<Request>()
        everyResponses(requests = requests, jsonResponse("""{"queue_status":"IN_PROGRESS"}"""))

        val response = service.status(" key ", "https://queue.fal.run/status/request-1")

        assertEquals("https://queue.fal.run/status/request-1", requests.single().url.toString())
        assertEquals("GET", requests.single().method)
        assertEquals("Key key", requests.single().header("Authorization"))
        assertEquals("IN_PROGRESS", service.statusValue(response))
    }

    @Test
    fun cancel_sendsDeleteToStatusUrl() = runBlocking {
        val requests = mutableListOf<Request>()
        everyResponses(requests = requests, bytesResponse(ByteArray(0)))

        service.cancel("key", "https://queue.fal.run/status/request-1")

        assertEquals("https://queue.fal.run/status/request-1", requests.single().url.toString())
        assertEquals("DELETE", requests.single().method)
        assertEquals("Key key", requests.single().header("Authorization"))
    }

    @Test
    fun runSync_httpErrorIncludesStatusAndBody() = runBlocking {
        everyResponses(
            requests = mutableListOf(),
            jsonResponse("""{"error":"bad key"}""", code = 401),
        )

        val thrown =
            assertThrows(IllegalStateException::class.java) {
                runBlocking {
                    service.runSync("key", "fal-ai/test-model", kotlinx.serialization.json.buildJsonObject {}, null)
                }
            }

        assertEquals("fal sync request failed: 401 bad key", thrown.message)
    }

    @Test
    fun result_httpErrorExtractsApiMessageWithoutHugeBase64Echo() = runBlocking {
        val hugeBase64 = "B".repeat(8_000)
        everyResponses(
            requests = mutableListOf(),
            jsonResponse(
                """
                {
                  "detail": [
                    {
                      "type": "content_policy_violation",
                      "msg": "Output video has sensitive content.",
                      "input": { "image_url": "data:image/png;base64,$hugeBase64" }
                    }
                  ]
                }
                """.trimIndent(),
                code = 422,
            ),
        )

        val thrown =
            assertThrows(IllegalStateException::class.java) {
                runBlocking {
                    service.result("key", "https://queue.fal.run/bytedance/seedance-2.0/requests/test-id")
                }
            }

        assertEquals(
            "fal queue result failed: 422 Output video has sensitive content.",
            thrown.message,
        )
        assertTrue((thrown.message?.length ?: 0) < 512)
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
    fun deriveResponseUrl_stripsStatusSuffix() {
        assertEquals(
            "https://queue.fal.run/fal-ai/video/requests/request-1",
            FalService.deriveResponseUrl("https://queue.fal.run/fal-ai/video/requests/request-1/status"),
        )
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
    fun resolveMediaBytes_invalidDataUri_throwsException() = runBlocking {
        assertThrows(IllegalStateException::class.java) {
            runBlocking { service.resolveMediaBytes("data:image/png;base64") } // missing comma
        }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { service.resolveMediaBytes("data:image/png;base64,") } // empty payload
        }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { service.resolveMediaBytes("data:image/png;base64,invalid@@base64!!") } // invalid base64
        }
    }

    @Test
    fun resolveMediaBytes_emptyBase64Decode_throwsException() = runBlocking {
        val emptyBase64 = Base64.getEncoder().encodeToString(ByteArray(0))
        assertThrows(IllegalStateException::class.java) {
            runBlocking { service.resolveMediaBytes("data:image/png;base64,$emptyBase64") }
        }
    }

    @Test
    fun downloadBytes_withApiKey_omitsAuthorizationHeader() = runBlocking {
        val requests = mutableListOf<Request>()
        everyResponses(requests = requests, bytesResponse("media".toByteArray()))

        service.downloadBytes("https://cdn.test/media.mp3", apiKey = "my-key")

        assertEquals("https://cdn.test/media.mp3", requests.single().url.toString())
        assertNull(requests.single().header("Authorization"))
    }

    @Test
    fun resolveMediaBytes_withApiKey_omitsAuthorizationHeaderAndRejectsHttp() = runBlocking {
        val requests = mutableListOf<Request>()
        everyResponses(requests = requests, bytesResponse("media".toByteArray()))

        service.resolveMediaBytes("//cdn.test/media.png", apiKey = "my-key")

        assertEquals("https://cdn.test/media.png", requests.single().url.toString())
        assertNull(requests.single().header("Authorization"))
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { service.resolveMediaBytes("http://cdn.test/media.png", apiKey = "my-key") }
        }
    }

    @Test
    fun submitQueue_rejectsUntrustedControlUrls() = runBlocking {
        everyResponses(
            requests = mutableListOf(),
            jsonResponse("""{"request_id":"req-1","status_url":"https://evil.example/status"}"""),
            jsonResponse(
                """{"request_id":"req-1","status_url":"https://queue.fal.run/status","response_url":"https://evilfal.ai/res"}""",
            ),
            jsonResponse(
                """{"request_id":"req-1","status_url":"https://queue.fal.run/status","cancel_url":"http://queue.fal.run/cancel"}""",
            ),
            jsonResponse("""{"request_id":"req-1","status_url":"https://user:pass@queue.fal.run/status"}"""),
        )

        repeat(4) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    service.submitQueue("key", "fal-ai/video", kotlinx.serialization.json.buildJsonObject {}, null)
                }
            }
        }
    }

    @Test
    fun queueMethods_acceptFalSubdomainsAndRejectUntrustedOrInsecureUrls() = runBlocking {
        val requests = mutableListOf<Request>()
        everyResponses(
            requests = requests,
            jsonResponse("""{"status":"COMPLETED"}"""),
            jsonResponse("""{"images":[]}"""),
            bytesResponse(ByteArray(0)),
        )

        service.status("key", "https://api.fal.ai/v1/status")
        service.result("key", "https://fal.run/v1/result")
        service.cancel("key", "https://queue.fal.run/v1/cancel")
        assertEquals(3, requests.size)

        listOf(
            "https://evil.example/status",
            "https://evilfal.ai/status",
            "http://queue.fal.run/status",
            "https://user:pass@queue.fal.run/status",
        ).forEach { badUrl ->
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { service.status("key", badUrl) }
            }
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { service.result("key", badUrl) }
            }
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { service.cancel("key", badUrl) }
            }
            assertThrows(IllegalArgumentException::class.java) {
                service.awaitStatusStream("key", badUrl)
            }
        }
        assertEquals(3, requests.size)
    }

    @Test
    fun runSyncAndSubmitQueue_rejectNonHttpsBaseUrl() = runBlocking {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                service.runSync("key", "fal-ai/test", kotlinx.serialization.json.buildJsonObject {}, "http://queue.fal.run")
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                service.submitQueue("key", "fal-ai/test", kotlinx.serialization.json.buildJsonObject {}, "http://fal.run")
            }
        }
    }

    @Test
    fun runSync_malformedJsonResponse_includesFailurePrefixInException() = runBlocking {
        everyResponses(
            requests = mutableListOf(),
            jsonResponse("not-json-at-all"),
        )

        val thrown =
            assertThrows(IllegalStateException::class.java) {
                runBlocking {
                    service.runSync("key", "fal-ai/test-model", kotlinx.serialization.json.buildJsonObject {}, null)
                }
            }

        assertTrue(thrown.message?.contains("fal sync request failed") == true)
    }

    @Test
    fun customBaseUrl_syncVsQueueMapping() = runBlocking {
        val requests = mutableListOf<Request>()
        everyResponses(
            requests = requests,
            jsonResponse("""{"images":[]}"""),
            jsonResponse("""{"request_id":"req-1","status_url":"https://queue.fal.run/status/req-1"}"""),
        )

        // Test custom sync mapping
        service.runSync("key", "fal-ai/test", kotlinx.serialization.json.buildJsonObject {}, "https://custom.run")
        assertEquals("https://custom.run/fal-ai/test", requests[0].url.toString())

        // Test custom queue mapping
        service.submitQueue("key", "fal-ai/test", kotlinx.serialization.json.buildJsonObject {}, "https://custom.run")
        assertEquals("https://custom.run/fal-ai/test", requests[1].url.toString())
    }

    @Test
    fun syncBaseUrl_falRunInput_usedDirectlyForSync() = runBlocking {
        val requests = mutableListOf<Request>()
        everyResponses(requests = requests, jsonResponse("""{"images":[]}"""))

        service.runSync("key", "fal-ai/test", kotlinx.serialization.json.buildJsonObject {}, "https://fal.run")

        assertEquals("https://fal.run/fal-ai/test", requests.single().url.toString())
    }

    @Test
    fun status_retriesTransient429BeforeSuccess() = runBlocking {
        val requests = mutableListOf<Request>()
        everyResponses(
            requests = requests,
            jsonResponse("""{"error":"rate limited"}""", code = 429),
            jsonResponse("""{"status":"COMPLETED"}"""),
        )

        val response = service.status("key", "https://queue.fal.run/status/request-1")

        assertEquals("COMPLETED", service.statusValue(response))
        assertEquals(2, requests.size)
    }

    @Test
    fun queueBaseUrl_falRunInput_remapsToQueueHost() = runBlocking {
        val requests = mutableListOf<Request>()
        everyResponses(
            requests = requests,
            jsonResponse("""{"request_id":"req-1","status_url":"https://queue.fal.run/status/req-1"}"""),
        )

        service.submitQueue("key", "fal-ai/video", kotlinx.serialization.json.buildJsonObject {}, "https://fal.run")

        assertEquals("https://queue.fal.run/fal-ai/video", requests.single().url.toString())
    }

    @Test
    @Tag("characterization")
    fun status_retriesExhaustedOnRepeated429_throwsLastErrorAfterThreeAttempts() = runTest {
        val requests = mutableListOf<Request>()
        everyResponses(
            requests = requests,
            jsonResponse("""{"error":"rate limited"}""", code = 429),
            jsonResponse("""{"error":"rate limited"}""", code = 429),
            jsonResponse("""{"error":"rate limited"}""", code = 429),
        )

        val thrown = statusFailure()

        assertEquals("fal queue status failed: 429 rate limited", thrown.message)
        assertEquals(3, requests.size)
        assertEquals(3_000L, testScheduler.currentTime)
    }

    @Test
    @Tag("characterization")
    fun status_nonRetryableError_doesNotRetry() = runTest {
        val requests = mutableListOf<Request>()
        everyResponses(
            requests = requests,
            jsonResponse("""{"error":"bad key"}""", code = 401),
        )

        val thrown = statusFailure()

        assertEquals("fal queue status failed: 401 bad key", thrown.message)
        assertEquals(1, requests.size)
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test
    @Tag("characterization")
    fun status_backoffSequence_waitsOneSecondThenTwoBeforeThirdAttempt() = runTest {
        val requests = mutableListOf<Request>()
        val callTimes = mutableListOf<Long>()
        everyTimedResponses(
            requests = requests,
            callTimes = callTimes,
            currentTimeMillis = { testScheduler.currentTime },
            jsonResponse("""{"error":"rate limited"}""", code = 429),
            jsonResponse("""{"error":"rate limited"}""", code = 429),
            jsonResponse("""{"status":"COMPLETED"}"""),
        )

        val response = service.status("key", "https://queue.fal.run/status/request-1")

        assertEquals("COMPLETED", service.statusValue(response))
        assertEquals(3, requests.size)
        assertEquals(listOf(0L, 1_000L, 3_000L), callTimes)
    }

    @Test
    @Tag("characterization")
    fun status_cancellationDuringBackoff_stopsFurtherAttempts() = runTest {
        val requests = mutableListOf<Request>()
        everyResponses(
            requests = requests,
            jsonResponse("""{"error":"rate limited"}""", code = 429),
        )

        val job =
            launch {
                service.status("key", "https://queue.fal.run/status/request-1")
            }
        runCurrent()
        assertEquals(1, requests.size)

        job.cancel()
        testScheduler.advanceUntilIdle()

        assertEquals(1, requests.size)
        assertTrue(job.isCancelled)
    }

    @Test
    @Tag("characterization")
    fun downloadBytes_retriesExhaustedOnRepeated429_throwsLastErrorAfterThreeAttempts() = runTest {
        val requests = mutableListOf<Request>()
        everyResponses(
            requests = requests,
            bytesResponse(byteArrayOf(1), code = 429),
            bytesResponse(byteArrayOf(1), code = 429),
            bytesResponse(byteArrayOf(1), code = 429),
        )

        val thrown = downloadFailure()

        assertEquals("fal media download failed: 429", thrown.message)
        assertEquals(3, requests.size)
        assertEquals(3_000L, testScheduler.currentTime)
    }

    @Test
    @Tag("characterization")
    fun downloadBytes_nonRetryableError_doesNotRetry() = runTest {
        val requests = mutableListOf<Request>()
        everyResponses(requests = requests, bytesResponse(byteArrayOf(1), code = 404))

        val thrown = downloadFailure()

        assertEquals("fal media download failed: 404", thrown.message)
        assertEquals(1, requests.size)
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test
    @Tag("characterization")
    fun downloadBytes_backoffSequence_waitsOneSecondThenTwoBeforeThirdAttempt() = runTest {
        val requests = mutableListOf<Request>()
        val callTimes = mutableListOf<Long>()
        everyTimedResponses(
            requests = requests,
            callTimes = callTimes,
            currentTimeMillis = { testScheduler.currentTime },
            bytesResponse(byteArrayOf(1), code = 429),
            bytesResponse(byteArrayOf(1), code = 503),
            bytesResponse("ok".encodeToByteArray()),
        )

        val body = service.downloadBytes("https://cdn.test/media.mp3")

        assertEquals("ok", body.decodeToString())
        assertEquals(3, requests.size)
        assertEquals(listOf(0L, 1_000L, 3_000L), callTimes)
    }

    @Test
    @Tag("characterization")
    fun downloadBytes_cancellationDuringBackoff_stopsFurtherAttempts() = runTest {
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

    private suspend fun statusFailure(): IllegalStateException {
        try {
            service.status("key", "https://queue.fal.run/status/request-1")
        } catch (thrown: IllegalStateException) {
            return thrown
        }
        throw AssertionError("expected IllegalStateException")
    }

    private suspend fun downloadFailure(): IllegalStateException {
        try {
            service.downloadBytes("https://cdn.test/media.mp3")
        } catch (thrown: IllegalStateException) {
            return thrown
        }
        throw AssertionError("expected IllegalStateException")
    }

    private fun everyResponses(
        requests: MutableList<Request>,
        vararg responses: Response,
    ) {
        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } answers {
            requests += firstArg<Request>()
            call
        }
        every { call.execute() } returnsMany responses.toList()
    }

    private fun everyTimedResponses(
        requests: MutableList<Request>,
        callTimes: MutableList<Long>,
        currentTimeMillis: () -> Long,
        vararg responses: Response,
    ) {
        val call = mockk<Call>()
        every { okHttpClient.newCall(any()) } answers {
            requests += firstArg<Request>()
            callTimes += currentTimeMillis()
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
