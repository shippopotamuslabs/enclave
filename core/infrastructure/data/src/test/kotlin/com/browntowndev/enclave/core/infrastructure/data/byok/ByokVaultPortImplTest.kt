package com.browntowndev.enclave.core.infrastructure.data.byok

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1159 HTTP discipline for [ByokVaultPortImpl]: the classification
 * mirrors `ProvidedHttpErrorKind` in `:core:infrastructure:inference`
 * (402 allowance, `key_not_provisioned` entitlement, entitlement only
 * on entitlement codes), and delete treats a server 404
 * `credential_not_found` as success.
 */
class ByokVaultPortImplTest {
    private fun portWith(
        code: Int,
        body: String,
    ): ByokVaultPortImpl {
        val interceptor =
            Interceptor { chain ->
                val request = chain.request()
                Response
                    .Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "Error")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
        return ByokVaultPortImpl(
            tokenPort = FakeProvidedInferenceTokenPort(),
            endpointPort = FakeProvidedEndpointsPort(),
            loggingPort = FakeLoggingPort(),
            okHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
        )
    }

    private fun errorBody(code: String) = """{"error":{"code":"$code","message":"m"}}"""

    @Test
    fun `delete treats a server 404 credential_not_found as success`() =
        runTest {
            portWith(404, errorBody("credential_not_found")).delete("cred-9")
        }

    @Test
    fun `delete surfaces a server 500 as Upstream`() {
            val error =
                assertThrows(ProvidedInferenceException.Upstream::class.java) {
                    runTest { portWith(500, errorBody("upstream_error")).delete("cred-9") }
                }
            assertEquals(500, error.status)
        }

    @Test
    fun `402 allowance_exhausted maps to AllowanceExhausted`() {
            assertThrows(ProvidedInferenceException.AllowanceExhausted::class.java) {
                runTest { portWith(402, errorBody("allowance_exhausted")).delete("cred-9") }
            }
        }

    @Test
    fun `key_not_provisioned maps to EntitlementRequired`() {
            val error =
                assertThrows(ProvidedInferenceException.EntitlementRequired::class.java) {
                    runTest { portWith(403, errorBody("key_not_provisioned")).delete("cred-9") }
                }
            assertEquals("key_not_provisioned", error.code)
        }

    @Test
    fun `a bare 403 with another code is Upstream, not entitlement`() {
            val error =
                assertThrows(ProvidedInferenceException.Upstream::class.java) {
                    runTest { portWith(403, errorBody("forbidden_other")).delete("cred-9") }
                }
            assertEquals(403, error.status)
            assertEquals("forbidden_other", error.code)
        }

    @Test
    fun `enroll parses server metadata through the domain provider table`() =
        runTest {
            val body = """{"id":"cred-9","provider":"deepseek","label":"Main","createdAtMs":7}"""
            val credential = portWith(200, body).enroll(ApiProvider.DEEPSEEK, "Main", "sk-x")
            assertEquals("cred-9", credential.id)
            assertEquals(ApiProvider.DEEPSEEK, credential.provider)
            assertEquals(7L, credential.createdAtMs)
        }

    @Test
    fun `enroll drops metadata with an unknown server provider as malformed`() {
            val body = """{"id":"cred-9","provider":"no-such-provider","label":"Main","createdAtMs":7}"""
            val error =
                assertThrows(ProvidedInferenceException.Upstream::class.java) {
                    runTest { portWith(200, body).enroll(ApiProvider.OPENAI, "Main", "sk-x") }
                }
            assertEquals("malformed_response", error.code)
            assertTrue(error.status == 200, "${error.status}")
        }
}
