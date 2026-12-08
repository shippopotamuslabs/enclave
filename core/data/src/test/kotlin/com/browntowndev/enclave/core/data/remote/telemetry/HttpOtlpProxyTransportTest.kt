package com.browntowndev.enclave.core.data.remote.telemetry

import com.browntowndev.enclave.core.data.sync.TelemetryUploadConfig
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException

class HttpOtlpProxyTransportTest {
    private class CapturingInterceptor(
        var statusCode: Int = 200,
        var failure: IOException? = null,
        var redirectLocation: String? = null,
    ) : Interceptor {
        var request: Request? = null
        var requestBody: String? = null
        val requests = mutableListOf<Request>()
        val requestBodies = mutableListOf<String?>()
        private var redirectsServed = 0

        override fun intercept(chain: Interceptor.Chain): Response {
            val captured = chain.request()
            request = captured
            requestBody =
                captured.body?.let { body ->
                    val buffer = Buffer()
                    body.writeTo(buffer)
                    buffer.readUtf8()
                }
            requests.add(captured)
            requestBodies.add(requestBody)
            failure?.let { throw it }
            val location = redirectLocation
            if (location != null && redirectsServed == 0) {
                redirectsServed++
                return Response
                    .Builder()
                    .request(captured)
                    .protocol(Protocol.HTTP_1_1)
                    .code(307)
                    .message("fake redirect")
                    .header("Location", location)
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            return Response
                .Builder()
                .request(captured)
                .protocol(Protocol.HTTP_1_1)
                .code(statusCode)
                .message("fake")
                .body("".toResponseBody("text/plain".toMediaType()))
                .build()
        }
    }

    private fun transport(
        interceptor: CapturingInterceptor,
        token: String?,
        enabled: Boolean = true,
        loggingPort: FakeLoggingPort = FakeLoggingPort(),
    ): HttpOtlpProxyTransport =
        HttpOtlpProxyTransport(
            client =
                OkHttpClient
                    .Builder()
                    .addInterceptor(interceptor)
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .build(),
            config = TelemetryUploadConfig(enabled = enabled),
            proxyBaseUrl = "https://us-central1-test-project.cloudfunctions.net/otelProxy",
            idTokenProvider = FirebaseIdTokenProvider { token },
            loggingPort = loggingPort,
        )

    @Test
    fun `send posts OTLP JSON to proxy v1 logs with bearer token when configured`() =
        runTest {
            val interceptor = CapturingInterceptor()
            val payload = """{"resourceLogs":[{"scopeLogs":[]}]}"""

            val result = transport(interceptor, token = "id-token-123").send(payload)

            assertTrue(result.isSuccess)
            val request = interceptor.request
            assertEquals("POST", request?.method)
            assertEquals(
                "https://us-central1-test-project.cloudfunctions.net/otelProxy/v1/logs",
                request?.url.toString(),
            )
            assertEquals("Bearer id-token-123", request?.header("Authorization"))
            assertEquals("application/json", request?.body?.contentType()?.toString()?.substringBefore(';'))
            assertEquals(payload, interceptor.requestBody)
        }

    @Test
    fun `send fails fast when telemetry upload is not configured`() =
        runTest {
            val interceptor = CapturingInterceptor()

            val result =
                transport(interceptor, token = "id-token-123", enabled = false)
                    .send("""{"resourceLogs":[]}""")

            assertTrue(result.isFailure)
            assertInstanceOf(IllegalStateException::class.java, result.exceptionOrNull())
            assertNull(interceptor.request)
        }

    @Test
    fun `send fails without network call when signed out`() =
        runTest {
            val interceptor = CapturingInterceptor()

            val result = transport(interceptor, token = null).send("""{"resourceLogs":[]}""")

            assertTrue(result.isFailure)
            assertInstanceOf(IOException::class.java, result.exceptionOrNull())
            assertNull(interceptor.request)
        }

    @Test
    fun `send fails on non-2xx proxy response without leaking token`() =
        runTest {
            val interceptor = CapturingInterceptor(statusCode = 403)
            val loggingPort = FakeLoggingPort()
            val transport =
                transport(interceptor, token = "secretBearerTokenValue", loggingPort = loggingPort)

            val result = transport.send("""{"resourceLogs":[]}""")

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message?.contains("403") == true)
            val warning = loggingPort.warningCalls.single().second
            assertFalse(warning.contains("secretBearerTokenValue"))
        }

    @Test
    fun `send scrubs tokens on transport failure`() =
        runTest {
            val interceptor =
                CapturingInterceptor(
                    failure = IOException("Failed with Bearer secretTransportToken12345"),
                )
            val loggingPort = FakeLoggingPort()
            val transport =
                transport(interceptor, token = "id-token-123", loggingPort = loggingPort)

            val result = transport.send("""{"resourceLogs":[]}""")

            assertTrue(result.isFailure)
            assertInstanceOf(IOException::class.java, result.exceptionOrNull())
            assertEquals(1, loggingPort.warningCalls.size)
            val warning = loggingPort.warningCalls.single().second
            assertFalse(warning.contains("secretTransportToken12345"))
            assertTrue(warning.contains(TelemetryPiiScrubber.REDACTED_SECRET))
        }


    @Test
    fun `send re-issues POST with body and authorization after alias redirect`() =
        runTest {
            val canonical = "https://otelproxy-abc123-uc.a.run.app/v1/logs"
            val interceptor = CapturingInterceptor(redirectLocation = canonical)
            val payload = """{"resourceLogs":[]}"""

            val result = transport(interceptor, token = "id-token-123").send(payload)

            assertTrue(result.isSuccess)
            assertEquals(2, interceptor.requests.size)
            val redirected = interceptor.requests[1]
            assertEquals("POST", redirected.method)
            assertEquals(canonical, redirected.url.toString())
            assertEquals("Bearer id-token-123", redirected.header("Authorization"))
            assertEquals(payload, interceptor.requestBodies[1])
        }

    @Test
    fun `proxy base url derives from project id`() {
        assertEquals(
            "https://us-central1-enclave-497101.cloudfunctions.net/otelProxy",
            otlpProxyBaseUrl("enclave-497101"),
        )
    }
}
