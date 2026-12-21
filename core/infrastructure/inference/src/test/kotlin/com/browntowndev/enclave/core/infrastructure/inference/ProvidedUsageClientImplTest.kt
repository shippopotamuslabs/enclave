package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsage
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ProvidedUsageClientImplTest {
    private var capturedRequest: Request? = null

    private fun clientWith(
        code: Int = 200,
        bodyText: String,
        token: String? = "test-id-token",
        endpointUrl: String? = "https://example.test/providedUsage",
        tokenPortOverride: ProvidedInferenceTokenPort? = null,
    ): ProvidedUsageClientImpl {
        val interceptor =
            Interceptor { chain ->
                val request = chain.request()
                capturedRequest = request
                Response
                    .Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "Error")
                    .body(bodyText.toResponseBody("application/json".toMediaType()))
                    .build()
            }
        return ProvidedUsageClientImpl(
            tokenPort = tokenPortOverride ?: FakeProvidedInferenceTokenPort(token),
            endpointPort = FakeProvidedEndpointsPort(usageUrl = endpointUrl),
            loggingPort = FakeLoggingPort(),
            okHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
        )
    }

    private fun successBody(): String =
        """
        {"ok":true,"periodKey":"m_2026-12","planKey":"freeAccess","allowanceMicroUsd":50000000,"settledTokensMicroUsd":12500000,"settledComputeMicroUsd":3250000,"reservedTokensMicroUsd":0,"reservedComputeMicroUsd":750000,"remainingMicroUsd":33500000,"periodEndMillis":1798761600000}
        """.trimIndent()

    @Test
    fun `parses the monthly split and sends only the bearer token`() =
        runBlocking {
            val result = clientWith(bodyText = successBody()).monthlyUsage()
            val success = result as ProvidedMonthlyUsageResult.Success
            assertEquals(
                ProvidedMonthlyUsage(
                    periodKey = "m_2026-12",
                    planKey = "freeAccess",
                    allowanceMicroUsd = 50_000_000,
                    settledTokensMicroUsd = 12_500_000,
                    settledComputeMicroUsd = 3_250_000,
                    reservedTokensMicroUsd = 0,
                    reservedComputeMicroUsd = 750_000,
                    periodEndMillis = 1_798_761_600_000,
                ),
                success.usage,
            )
            assertEquals(15_750_000, success.usage.usedMicroUsd)
            assertEquals(33_500_000, success.usage.remainingMicroUsd)
            assertEquals("GET", capturedRequest?.method)
            assertEquals("Bearer test-id-token", capturedRequest?.header("Authorization"))
            assertEquals(null, capturedRequest?.body)
        }

    @Test
    fun `no token is signed out and no request is sent`() =
        runBlocking {
            val result = clientWith(bodyText = successBody(), token = null).monthlyUsage()
            assertEquals(ProvidedMonthlyUsageResult.SignedOut, result)
            assertEquals(null, capturedRequest)
        }

    @Test
    fun `missing endpoint is unavailable not configured`() =
        runBlocking {
            val result = clientWith(bodyText = successBody(), endpointUrl = null).monthlyUsage()
            assertEquals(
                ProvidedMonthlyUsageResult.Unavailable("not_configured"),
                result,
            )
        }

    @Test
    fun `maps http errors to typed results`() =
        runBlocking {
            fun errorBody(code: String) = """{"error":{"code":"$code","message":"m"}}"""
            val cases =
                listOf(
                    Triple(401, errorBody("unauthenticated"), ProvidedMonthlyUsageResult.Unauthenticated),
                    Triple(
                        403,
                        errorBody("entitlement_required"),
                        ProvidedMonthlyUsageResult.EntitlementRequired("entitlement_required"),
                    ),
                    Triple(429, errorBody("rate_limited"), ProvidedMonthlyUsageResult.RateLimited),
                    Triple(
                        500,
                        errorBody("internal"),
                        ProvidedMonthlyUsageResult.Unavailable("internal"),
                    ),
                )
            for ((status, body, expected) in cases) {
                val result = clientWith(code = status, bodyText = body).monthlyUsage()
                assertEquals(expected, result, "status=$status")
            }
        }

    @Test
    fun `malformed success payload is unavailable not zeros`() =
        runBlocking {
            val result = clientWith(bodyText = """{"ok":true,"periodKey":"m_2026-12"}""").monthlyUsage()
            assertTrue(
                result is ProvidedMonthlyUsageResult.Unavailable,
                "was $result",
            )
        }

    @Test
    fun `token provider throwing maps to unavailable not exception`() =
        runBlocking {
            val throwing =
                ProvidedInferenceTokenPort { throw IllegalStateException("token boom") }
            val result =
                clientWith(bodyText = successBody(), tokenPortOverride = throwing).monthlyUsage()
            assertEquals(ProvidedMonthlyUsageResult.Unavailable("unavailable"), result)
        }

    @Test
    fun `malformed endpoint url maps to unavailable not exception`() =
        runBlocking {
            val result =
                clientWith(bodyText = successBody(), endpointUrl = "not-a-valid-url").monthlyUsage()
            assertEquals(ProvidedMonthlyUsageResult.Unavailable("unavailable"), result)
        }
}
