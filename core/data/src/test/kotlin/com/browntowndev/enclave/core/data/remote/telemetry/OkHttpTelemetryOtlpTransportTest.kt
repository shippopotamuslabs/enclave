package com.browntowndev.enclave.core.data.remote.telemetry

import com.browntowndev.enclave.core.data.sync.TelemetryUploadConfig
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OkHttpTelemetryOtlpTransportTest {
    @Test
    fun `send omits raw response body and scrubs error details on failure`() =
        runTest {
            val loggingPort = FakeLoggingPort()
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor(
                        Interceptor { chain ->
                            Response
                                .Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(401)
                                .message("Unauthorized Bearer secretTokenInStatus12345")
                                .body(
                                    """{"error":"raw secret payload sk-ant-secretBody123456"}"""
                                        .toResponseBody("application/json".toMediaType()),
                                ).build()
                        },
                    ).build()
            val transport =
                OkHttpTelemetryOtlpTransport(
                    okHttpClient = client,
                    config =
                        TelemetryUploadConfig(
                            endpointUrl = "https://otlp.example.com",
                            apiKey = "glc_eyJvIjoiMTIzIn0=",
                        ),
                    loggingPort = loggingPort,
                )

            val result = transport.send("""{"resourceLogs":[]}""")

            assertTrue(result.isFailure)
            assertEquals(2, loggingPort.warningCalls.size)
            val allWarnings = loggingPort.warningCalls.joinToString("\n") { it.second }
            assertFalse(allWarnings.contains("sk-ant-secretBody123456"))
            assertFalse(allWarnings.contains("secretTokenInStatus12345"))
            assertTrue(allWarnings.contains("bodyChars="))
            assertTrue(allWarnings.contains(TelemetryPiiScrubber.REDACTED_SECRET))
        }
}
