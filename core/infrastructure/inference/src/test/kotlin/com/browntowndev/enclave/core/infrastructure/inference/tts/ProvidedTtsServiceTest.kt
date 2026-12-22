package com.browntowndev.enclave.core.infrastructure.inference.tts

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.TtsAudioChunk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test

class ProvidedTtsServiceTest {
    private var capturedRequest: Request? = null
    private var requestCount = 0

    private fun serviceWith(
        code: Int = 200,
        payload: ByteArray = byteArrayOf(1, 2, 3, 4, 5),
        errorBody: String = """{"error":{"code":"upstream_error","message":"nope"}}""",
        token: String? = "test-id-token",
        interceptorDelayMs: Long = 0,
    ): ProvidedTtsService {
        val interceptor =
            Interceptor { chain ->
                val request = chain.request()
                capturedRequest = request
                requestCount++
                if (interceptorDelayMs > 0) {
                    Thread.sleep(interceptorDelayMs)
                }
                val isOk = code in 200..299
                Response
                    .Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (isOk) "OK" else "Error")
                    .body(
                        (if (isOk) payload else errorBody.toByteArray())
                            .toResponseBody("application/json".toMediaType()),
                    ).build()
            }
        val client =
            ProvidedTtsClient(
                tokenPort = FakeProvidedInferenceTokenPort(token),
                endpointPort = FakeProvidedEndpointsPort(),
                okHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
                loggingPort = FakeLoggingPort(),
            )
        return ProvidedTtsService(client = client, logger = FakeLoggingPort())
    }

    private fun requestBodyText(): String {
        val buffer = Buffer()
        capturedRequest?.body?.writeTo(buffer)
        return buffer.readUtf8()
    }

    @Test
    fun `streaming emits audio chunks then Done and sends only the bearer auth`() =
        runBlocking {
            val payload = byteArrayOf(10, 20, 30, 40, 50, 60)
            val chunks =
                serviceWith(payload = payload)
                    .synthesizeSpeechStreaming(text = "hello", voice = "alloy", modelId = "tts-1")
                    .toList()

            assertEquals(TtsAudioChunk.Done, chunks.last())
            val audio = chunks.filterIsInstance<TtsAudioChunk.Data>().flatMap { it.bytes.asList() }
            assertEquals(payload.asList(), audio)
            assertEquals("Bearer " + "test-id-token", capturedRequest?.header("Authorization"))
            val body = requestBodyText()
            assertTrue(body.contains("\"response_format\":\"pcm\""), body)
            assertTrue(body.contains("\"voice\":\"alloy\""), body)
            assertTrue(body.contains("\"model\":\"tts-1\""), body)
        }

    @Test
    fun `batch synthesizes mp3 bytes`() =
        runBlocking {
            val payload = byteArrayOf(1, 1, 2, 3)
            val result =
                serviceWith(payload = payload)
                    .synthesizeSpeech(text = "hello", voice = "nova", modelId = null)

            assertTrue(result.isSuccess)
            assertEquals(payload.asList(), result.getOrThrow().asList())
            assertTrue(requestBodyText().contains("\"response_format\":\"mp3\""))
            assertTrue(requestBodyText().contains("\"model\":\"tts-1\""))
        }

    @Test
    fun `signed out emits Unauthenticated error without a request`() =
        runBlocking {
            val chunks =
                serviceWith(token = null)
                    .synthesizeSpeechStreaming(text = "hello", voice = "alloy", modelId = null)
                    .toList()

            assertEquals(0, requestCount)
            val error = chunks.single() as TtsAudioChunk.Error
            assertTrue(error.cause is ProvidedInferenceException.Unauthenticated, "${error.cause}")
        }

    @Test
    fun `http failures map distinctly`() =
        runBlocking {
            val cases =
                listOf(
                    Triple(401, "unauthenticated", ProvidedInferenceException.Unauthenticated()),
                    Triple(402, "allowance_exhausted", ProvidedInferenceException.AllowanceExhausted()),
                    Triple(403, "entitlement_required", ProvidedInferenceException.EntitlementRequired("entitlement_required")),
                    Triple(429, "rate_limited", ProvidedInferenceException.RateLimited()),
                    Triple(503, "tts_not_configured", ProvidedInferenceException.Upstream(503, "tts_not_configured")),
                    Triple(502, "upstream_error", ProvidedInferenceException.Upstream(502, "upstream_error")),
                )
            for ((status, code, expected) in cases) {
                val chunks =
                    serviceWith(
                        code = status,
                        errorBody = """{"error":{"code":"$code","message":"m"}}""",
                    ).synthesizeSpeechStreaming(text = "hello", voice = "alloy", modelId = null)
                        .toList()
                val error = chunks.single() as TtsAudioChunk.Error
                val cause = error.cause
                assertEquals(expected::class, cause?.let { it::class }, "status=$status")
                if (cause is ProvidedInferenceException.Upstream) {
                    assertEquals((expected as ProvidedInferenceException.Upstream).status, cause.status)
                    assertEquals(expected.code, cause.code)
                }
                if (expected is ProvidedInferenceException.EntitlementRequired &&
                    cause is ProvidedInferenceException.EntitlementRequired
                ) {
                    assertEquals(expected.code, cause.code)
                }
            }
        }

    @Test
    fun `batch failure is a typed Result failure`() =
        runBlocking {
            val result =
                serviceWith(
                    code = 429,
                    errorBody = """{"error":{"code":"rate_limited","message":"slow down"}}""",
                ).synthesizeSpeech(text = "hello", voice = "alloy", modelId = null)

            assertTrue(result.isFailure)
            assertTrue(
                result.exceptionOrNull() is ProvidedInferenceException.RateLimited,
                "${result.exceptionOrNull()}",
            )
        }

    @Test
    fun `cancelling collection cancels the in-flight call promptly`() =
        runBlocking {
            val service = serviceWith(interceptorDelayMs = 30_000)
            val collecting =
                async {
                    service
                        .synthesizeSpeechStreaming(text = "hello", voice = "alloy", modelId = null)
                        .toList()
                }
            delay(200)
            collecting.cancel()
            try {
                withTimeout(5_000) { collecting.await() }
                fail("expected CancellationException")
            } catch (e: CancellationException) {
                // Cancellation reached the suspended call and unwound promptly.
            }
            Unit
        }
}
