package com.browntowndev.enclave.core.infrastructure.inference.media

import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ProvidedMediaClientTest {
    private fun client(
        status: Int,
        body: String,
        entitlementPort: FakeEntitlementPort,
    ): ProvidedMediaClient {
        val okHttp =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    Response
                        .Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(status)
                        .message("test")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }.build()
        return ProvidedMediaClient(
            tokenPort = ProvidedInferenceTokenPort { "token" },
            endpointsPort = ProvidedEndpointsPort { "https://functions.test/$it" },
            loggingPort = FakeLoggingPort(),
            okHttpClient = okHttp,
            entitlementPort = entitlementPort,
        )
    }

    private suspend fun expectFailure(block: suspend () -> Unit) {
        val thrown = runCatching { block() }.exceptionOrNull()
        assertTrue(thrown is IllegalStateException)
    }

    @Test
    fun `explicit entitlement_required 403 reports denial`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.Entitled(), isAuthenticated = { true })
            val mediaClient =
                client(
                    status = 403,
                    body = """{"error":{"code":"entitlement_required","message":"nope"}}""",
                    entitlementPort = entitlementPort,
                )
            expectFailure { mediaClient.postResult("img", buildJsonObject {}) }
            assertEquals(EntitlementState.NotEntitled, entitlementPort.entitlementState.value)
        }

    @Test
    fun `blank 403 does not synthesize entitlement denial`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.Entitled(), isAuthenticated = { true })
            val mediaClient = client(status = 403, body = "", entitlementPort = entitlementPort)
            expectFailure { mediaClient.postResult("img", buildJsonObject {}) }
            assertEquals(EntitlementState.Entitled(), entitlementPort.entitlementState.value)
        }

    @Test
    fun `explicit unauthenticated 401 reports sign-in denial`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.Entitled(), isAuthenticated = { true })
            val mediaClient =
                client(
                    status = 401,
                    body = """{"error":{"code":"unauthenticated","message":"expired"}}""",
                    entitlementPort = entitlementPort,
                )
            expectFailure { mediaClient.postResult("img", buildJsonObject {}) }
            assertEquals(EntitlementState.SignedOut, entitlementPort.entitlementState.value)
        }
}
