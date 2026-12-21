package com.browntowndev.enclave.core.infrastructure.inference.tts.media

import com.browntowndev.enclave.core.infrastructure.inference.tts.ProvidedTtsClient
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test

class ProvidedMediaStreamServiceTest {
    private fun serviceWith(
        code: Int = 200,
        payload: ByteArray = byteArrayOf(7, 8, 9),
        errorBody: String = """{"error":{"code":"rate_limited","message":"slow down"}}""",
    ): ProvidedMediaStreamService {
        val interceptor =
            Interceptor { chain ->
                val request = chain.request()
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
                tokenPort = FakeProvidedInferenceTokenPort(),
                endpointPort = FakeProvidedEndpointsPort(),
                okHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
                loggingPort = FakeLoggingPort(),
            )
        return ProvidedMediaStreamService(client = client, logger = FakeLoggingPort())
    }

    @Test
    fun `openStream returns the mp3 body as a live stream`() =
        runBlocking {
            val payload = byteArrayOf(7, 8, 9, 10)
            val stream =
                serviceWith(payload = payload)
                    .openStream(text = "hello", voice = "alloy", modelId = "tts-1")

            assertEquals("audio/mpeg", stream.mimeType)
            stream.stream.use { input ->
                val buffer = Buffer()
                buffer.write(input.readBytes())
                assertArrayEquals(payload, buffer.snapshot().toByteArray())
            }
        }

    @Test
    fun `pre-first-byte failure throws the typed exception distinctly`() =
        runBlocking {
            try {
                serviceWith(code = 429)
                    .openStream(text = "hello", voice = "alloy", modelId = null)
                fail("expected RateLimited")
            } catch (e: ProvidedInferenceException.RateLimited) {
                assertTrue(true)
            }
            try {
                serviceWith(
                    code = 503,
                    errorBody = """{"error":{"code":"tts_not_configured","message":"m"}}""",
                ).openStream(text = "hello", voice = "alloy", modelId = null)
                fail("expected Upstream 503")
            } catch (e: ProvidedInferenceException.Upstream) {
                assertEquals(503, e.status)
                assertEquals("tts_not_configured", e.code)
            }
        }
}
