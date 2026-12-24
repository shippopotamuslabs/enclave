package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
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
 * (ENC-942 dedupe): pins the divergences that must survive extracting the
 * common pipeline — per-client HTTP-error vocabularies, endpoint-missing
 * messages, blank-token handling, and the unsupported sendPrompt surface.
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
            vaultCredentialId = "cred-42",
            provider = provider,
            modelId = "gpt-5",
            modelType = ModelType.MAIN,
            tokenPort = FakeProvidedInferenceTokenPort(token),
            endpointPort = FakeProvidedEndpointsPort(inferenceUrl = inferenceUrl),
            loggingPort = FakeLoggingPort(),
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
            loggingPort = FakeLoggingPort(),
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

    // --- HTTP error vocabularies diverge by design and must stay divergent ---

    @Test
    fun `BYOK proxy maps only its gate codes by string and passes everything else upstream`() =
        runBlocking {
            suspend fun byokError(
                status: Int,
                code: String,
            ): Throwable =
                runCatching { runByokTurn(byokService(code = status, bodyText = errorBody(code))) }
                    .exceptionOrNull() ?: error("expected failure for $status/$code")

            // 402 allowance has no BYOK gate case: stays a passed-through upstream error.
            val allowance = byokError(402, "allowance_exhausted")
            assertTrue(allowance is ProvidedInferenceException.Upstream, "$allowance")
            assertEquals(402, (allowance as ProvidedInferenceException.Upstream).status)
            assertEquals("allowance_exhausted", allowance.code)

            // key_not_provisioned is a Provided-only entitlement alias; BYOK passes it upstream.
            val unprovisioned = byokError(403, "key_not_provisioned")
            assertTrue(unprovisioned is ProvidedInferenceException.Upstream, "$unprovisioned")
            assertEquals(403, (unprovisioned as ProvidedInferenceException.Upstream).status)
            assertEquals("key_not_provisioned", unprovisioned.code)

            // Blank upstream code falls back to upstream_error.
            val blank = byokError(500, "")
            assertTrue(blank is ProvidedInferenceException.Upstream, "$blank")
            assertEquals(500, (blank as ProvidedInferenceException.Upstream).status)
            assertEquals("upstream_error", blank.code)
        }

    @Test
    fun `Provided maps 401 by status even when the code is an upstream rejection`() =
        runBlocking {
            // ProvidedHttpErrorKind checks status first: 401 always means the
            // session, unlike BYOK where 401+invalid_api_key stays Upstream.
            val thrown =
                runCatching {
                    runProvidedTurn(providedService(code = 401, bodyText = errorBody("invalid_api_key")))
                }.exceptionOrNull()
            assertTrue(thrown is ProvidedInferenceException.Unauthenticated, "$thrown")

            val blank =
                runCatching { runProvidedTurn(providedService(code = 500, bodyText = errorBody(""))) }
                    .exceptionOrNull()
            assertTrue(blank is ProvidedInferenceException.Upstream, "$blank")
            assertEquals(500, (blank as ProvidedInferenceException.Upstream).status)
            assertEquals("upstream_error", (blank as ProvidedInferenceException.Upstream).code)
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
