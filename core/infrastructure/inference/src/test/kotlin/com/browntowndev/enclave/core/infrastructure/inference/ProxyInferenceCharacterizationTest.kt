package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Characterization for the BYOK-proxy / Provided turn pipeline shared by
 * [ByokProxyInferenceServiceImpl] and [ProvidedInferenceServiceImpl]
 * (ENC-942 dedupe, ENC-1145 code-only mapping): pins code-only HTTP error
 * classification, BYOK isolation from Provided-only billing/key codes,
 * endpoint-missing messages, blank-token handling, and unsupported sendPrompt.
 */
class ProxyInferenceCharacterizationTest {
    private var capturedRequest: Request? = null

    private fun clientReturning(
        code: Int,
        bodyText: String,
    ): OkHttpClient {
        val body = bodyText.toResponseBody("application/json".toMediaType())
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
                    .body(body)
                    .build()
            }
        return OkHttpClient.Builder().addInterceptor(interceptor).build()
    }

    private fun byokService(
        code: Int = 200,
        bodyText: String = "",
        token: String? = "test-id-token",
        provider: ApiProvider = ApiProvider.OPENAI,
        inferenceUrl: String? = "https://example.test/inferenceProxy",
    ): ByokProxyInferenceServiceImpl =
        ByokProxyInferenceServiceImpl(
            identity =
                ByokProxyIdentity(
                    vaultCredentialId = "cred-42",
                    provider = provider,
                    modelId = "gpt-5",
                    modelType = ModelType.MAIN,
                ),
            tokenPort = FakeProvidedInferenceTokenPort(token),
            endpointPort = FakeProvidedEndpointsPort(inferenceUrl = inferenceUrl),
            telemetry = FakeTelemetry(),
            okHttpClient = clientReturning(code, bodyText),
        )

    private fun providedService(
        code: Int = 200,
        bodyText: String = "",
        token: String? = "test-id-token",
        inferenceUrl: String? = "https://example.test/inferenceProxy",
    ): ProvidedInferenceServiceImpl =
        ProvidedInferenceServiceImpl(
            catalogModelId = "openai/gpt-5",
            modelType = ModelType.MAIN,
            tokenPort = FakeProvidedInferenceTokenPort(token),
            endpointPort = FakeProvidedEndpointsPort(inferenceUrl = inferenceUrl),
            telemetry = FakeTelemetry(),
            okHttpClient = clientReturning(code, bodyText),
        )

    private fun messages() = listOf(AgentLoopMessage(id = "m1", role = Role.USER, content = "hi"))

    private suspend fun runByokTurn(service: ByokProxyInferenceServiceImpl) =
        service.completeSingleTurn(
            sessionMessages = messages(),
            systemPrompt = "",
            contextSidecars = null,
            availableTools = emptyList(),
            allowToolCall = false,
            onTextToken = {},
            onThinkingToken = {},
            options = GenerationOptions(reasoningBudget = 0),
        )

    private suspend fun runProvidedTurn(service: ProvidedInferenceServiceImpl) =
        service.completeSingleTurn(
            sessionMessages = messages(),
            systemPrompt = "",
            contextSidecars = null,
            availableTools = emptyList(),
            allowToolCall = false,
            onTextToken = {},
            onThinkingToken = {},
            options = GenerationOptions(reasoningBudget = 0),
        )

    private fun errorBody(code: String) = """{"error":{"code":"$code","message":"m"}}"""

    // --- HTTP error contract is code-only across both proxy clients (ENC-1145) ---

    @Test
    fun `both proxy clients classify strictly by server error code regardless of HTTP status`() =
        runBlocking {
            suspend fun byokError(
                status: Int,
                code: String,
            ): Throwable =
                runCatching { runByokTurn(byokService(code = status, bodyText = errorBody(code))) }
                    .exceptionOrNull() ?: error("expected failure for $status/$code")

            suspend fun providedError(
                status: Int,
                code: String,
            ): Throwable =
                runCatching { runProvidedTurn(providedService(code = status, bodyText = errorBody(code))) }
                    .exceptionOrNull() ?: error("expected failure for $status/$code")

            // Provided maps its own billing/key codes; BYOK keeps them in Upstream.
            assertTrue(providedError(402, "allowance_exceeded") is ProvidedInferenceException.AllowanceExhausted)
            assertTrue(providedError(403, "provided_key_not_provisioned") is ProvidedInferenceException.KeyNotProvisioned)
            val byokAllowance = byokError(402, "allowance_exceeded")
            assertTrue(byokAllowance is ProvidedInferenceException.Upstream, "$byokAllowance")
            assertEquals("allowance_exceeded", (byokAllowance as ProvidedInferenceException.Upstream).code)
            val byokKey = byokError(403, "provided_key_not_provisioned")
            assertTrue(byokKey is ProvidedInferenceException.Upstream, "$byokKey")
            assertEquals("provided_key_not_provisioned", (byokKey as ProvidedInferenceException.Upstream).code)

            // Non-gate codes keep their exact code in Upstream even when status is 401/402/403/404/429.
            val rejected = byokError(401, "byok_key_rejected")
            assertTrue(rejected is ProvidedInferenceException.Upstream, "$rejected")
            assertEquals("byok_key_rejected", (rejected as ProvidedInferenceException.Upstream).code)

            val providedUpstream = providedError(401, "provided_upstream_error")
            assertTrue(providedUpstream is ProvidedInferenceException.Upstream, "$providedUpstream")
            assertEquals("provided_upstream_error", (providedUpstream as ProvidedInferenceException.Upstream).code)

            // Blank code falls back to each branch's own upstream code.
            val byokBlank = byokError(500, "")
            assertTrue(byokBlank is ProvidedInferenceException.Upstream, "$byokBlank")
            assertEquals("byok_upstream_error", (byokBlank as ProvidedInferenceException.Upstream).code)

            val providedBlank = providedError(500, "")
            assertTrue(providedBlank is ProvidedInferenceException.Upstream, "$providedBlank")
            assertEquals("provided_upstream_error", (providedBlank as ProvidedInferenceException.Upstream).code)
        }

    // --- Shared pre-request pipeline ---

    @Test
    fun `blank id token throws Unauthenticated without a request on both clients`() =
        runBlocking {
            val byokError =
                runCatching { runByokTurn(byokService(token = " ")) }.exceptionOrNull()
            assertTrue(byokError is ProvidedInferenceException.Unauthenticated, "$byokError")
            assertEquals(null, capturedRequest)

            val providedError =
                runCatching { runProvidedTurn(providedService(token = "")) }.exceptionOrNull()
            assertTrue(providedError is ProvidedInferenceException.Unauthenticated, "$providedError")
            assertEquals(null, capturedRequest)
        }

    @Test
    fun `missing endpoint throws NotConfigured with each client message`() =
        runBlocking {
            val byokError =
                runCatching { runByokTurn(byokService(inferenceUrl = null)) }.exceptionOrNull()
            assertTrue(byokError is InferenceModelNotConfiguredException, "$byokError")
            assertEquals("BYOK proxy endpoint is not configured.", byokError?.message)

            val providedError =
                runCatching { runProvidedTurn(providedService(inferenceUrl = null)) }.exceptionOrNull()
            assertTrue(providedError is InferenceModelNotConfiguredException, "$providedError")
            assertEquals("Provided inference endpoint is not configured.", providedError?.message)
        }

    @Test
    fun `BYOK provider without a vault id throws NotConfigured before any request`() =
        runBlocking {
            val thrown =
                runCatching { runByokTurn(byokService(provider = ApiProvider.PROVIDED)) }.exceptionOrNull()
            assertTrue(thrown is InferenceModelNotConfiguredException, "$thrown")
            assertEquals("Enclave Cloud credentials cannot use the BYOK proxy.", thrown?.message)
            assertEquals(null, capturedRequest)
        }

    @Test
    fun `ineligible BYOK provider throws NotConfigured before malformed metadata can fail body building`() =
        runBlocking {
            // call_id as a JSON object (not a primitive) makes
            // AgentLoopMessage.metadata() throw a raw IllegalStateException
            // via jsonPrimitive during buildRequestBody. Eligibility was
            // validated before body building at HEAD, so the typed
            // not-configured error must still win (ENC-942 fix round 3).
            val malformed =
                listOf(
                    AgentLoopMessage(
                        id = "m1",
                        role = Role.USER,
                        content = "hi",
                        metadataJson = """{"call_id":{"nested":true}}""",
                    ),
                )
            val thrown =
                runCatching {
                    byokService(provider = ApiProvider.PROVIDED).completeSingleTurn(
                        sessionMessages = malformed,
                        systemPrompt = "",
                        contextSidecars = null,
                        availableTools = emptyList(),
                        allowToolCall = false,
                        onTextToken = {},
                        onThinkingToken = {},
                        options = GenerationOptions(reasoningBudget = 0),
                    )
                }.exceptionOrNull()
            assertTrue(thrown is InferenceModelNotConfiguredException, "$thrown")
            assertEquals("Enclave Cloud credentials cannot use the BYOK proxy.", thrown?.message)
            assertEquals(null, capturedRequest)
        }

    // --- Unsupported surface and baseUrl ---

    @Test
    fun `sendPrompt stays unsupported with the client-specific message`() {
        val byokError =
            runCatching { byokService().sendPrompt("hi", false) }.exceptionOrNull()
        assertTrue(byokError is IllegalStateException, "$byokError")
        assertEquals(
            "sendPrompt not supported; ByokProxyInferenceServiceImpl is wrapped by RustLoopInferenceService",
            byokError?.message,
        )

        val providedError =
            runCatching {
                providedService().sendPrompt("hi", GenerationOptions(reasoningBudget = 0), false)
            }.exceptionOrNull()
        assertTrue(providedError is IllegalStateException, "$providedError")
        assertEquals(
            "sendPrompt not supported; ProvidedInferenceServiceImpl is wrapped by RustLoopInferenceService",
            providedError?.message,
        )
    }

    @Test
    fun `baseUrl mirrors the configured inference proxy endpoint`() {
        assertEquals("https://example.test/inferenceProxy", byokService().baseUrl)
        assertEquals("https://example.test/inferenceProxy", providedService().baseUrl)
        assertEquals(null, byokService(inferenceUrl = null).baseUrl)
        assertEquals(null, providedService(inferenceUrl = null).baseUrl)
    }
}
