package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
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
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ByokProxyInferenceServiceImplTest {
    private var capturedRequest: Request? = null
    private var capturedBody: String? = null

    private fun serviceWith(
        code: Int = 200,
        body: ResponseBody,
        token: String? = "test-id-" + "token",
        provider: ApiProvider = ApiProvider.OPENAI,
    ): ByokProxyInferenceServiceImpl {
        val interceptor =
            Interceptor { chain ->
                val request = chain.request()
                capturedRequest = request
                capturedBody =
                    request.body?.let { requestBody ->
                        val buffer = Buffer()
                        requestBody.writeTo(buffer)
                        buffer.readUtf8()
                    }
                Response
                    .Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "Error")
                    .body(body)
                    .build()
            }
        return ByokProxyInferenceServiceImpl(
            identity =
                ByokProxyIdentity(
                    vaultCredentialId = "cred-42",
                    provider = provider,
                    modelId = "gpt-5",
                    modelType = ModelType.MAIN,
                ),
            tokenPort = FakeProvidedInferenceTokenPort(token),
            endpointPort = FakeProvidedEndpointsPort(),
            telemetry = FakeTelemetry(),
            okHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
        )
    }

    private fun messages() = listOf(AgentLoopMessage(id = "m1", role = Role.USER, content = "hi"))

    private fun sseBody(text: String): ResponseBody = text.toResponseBody("text/event-stream".toMediaType())

    private suspend fun runTurn(service: ByokProxyInferenceServiceImpl) =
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

    @Test
    fun `streams SSE and wraps the turn in the inferenceProxy BYOK envelope without any key`() =
        runBlocking {
            val bodyText =
                """data: {"choices":[{"delta":{"content":"Hel"},"finish_reason":null}]}""" + "\n" +
                    """data: {"choices":[{"delta":{"content":"lo"},"finish_reason":"stop"}]}""" + "\n" +
                    "data: [DONE]\n"
            val service = serviceWith(body = sseBody(bodyText))

            val result = runTurn(service)

            assertEquals("Hello", result.assistantText)
            assertEquals(AgentFinishReason.Stop, result.finishReason)
            assertEquals("Bearer " + "test-id-" + "token", capturedRequest?.header("Authorization"))
            // ENC-1161: BYOK turns resolve the unified inferenceProxy endpoint.
            assertEquals("https://example.test/inferenceProxy", capturedRequest?.url.toString())
            val body = capturedBody.orEmpty()
            assertTrue(body.contains(""""credentialId":"cred-42""""), body)
            assertTrue(body.contains(""""provider":"openai""""), body)
            assertTrue(body.contains(""""path":"/chat/completions""""), body)
            assertTrue(body.contains(""""model":"gpt-5""""), body)
            assertTrue(!body.contains("apiKey") && !body.contains("api_key"), body)
        }

    @Test
    fun `signed out throws Unauthenticated without a request`() =
        runBlocking {
            val service = serviceWith(body = sseBody(""), token = null)
            val error =
                runCatching { runTurn(service) }.exceptionOrNull()
            assertTrue(error is ProvidedInferenceException.Unauthenticated, "$error")
            assertEquals(null, capturedRequest)
        }

    @Test
    fun `proxy gate errors map to typed exceptions by code`() =
        runBlocking {
            suspend fun expectError(
                status: Int,
                code: String,
            ): Throwable {
                val body = sseBody("""{"error":{"code":"$code","message":"m"}}""")
                val service = serviceWith(code = status, body = body)
                return runCatching { runTurn(service) }.exceptionOrNull()
                    ?: error("expected failure for $status/$code")
            }

            assertTrue(expectError(401, "unauthenticated") is ProvidedInferenceException.Unauthenticated)
            assertTrue(expectError(403, "entitlement_required") is ProvidedInferenceException.EntitlementRequired)
            assertTrue(expectError(429, "rate_limited") is ProvidedInferenceException.RateLimited)
            // Passed-through upstream rejection keeps its status+code and
            // is NOT mistaken for a signed-out session.
            val upstream = expectError(401, "invalid_api_key")
            assertTrue(upstream is ProvidedInferenceException.Upstream, "$upstream")
            assertEquals(401, (upstream as ProvidedInferenceException.Upstream).status)
            assertEquals("invalid_api_key", upstream.code)
        }

    @Test
    fun `exposes resolved model slug and sanitized provider base url`() {
        val openai = serviceWith(body = sseBody(""))
        assertEquals("gpt-5", openai.resolvedModelId)
        assertEquals("https://api.openai.com/v1", openai.telemetryProvider)

        val custom =
            ByokProxyInferenceServiceImpl(
                identity =
                    ByokProxyIdentity(
                        vaultCredentialId = "cred-42",
                        provider = ApiProvider.OPENROUTER,
                        modelId = "nvidia/nemotron-3.5-lightning:free",
                        modelType = ModelType.DEFAULT,
                    ),
                tokenPort = FakeProvidedInferenceTokenPort("tok"),
                endpointPort = FakeProvidedEndpointsPort(),
                telemetry = FakeTelemetry(),
                providerBaseUrl = "https://user:pass@openrouter.ai/api/v1/?key=secret#frag",
            )
        assertEquals("nvidia/nemotron-3.5-lightning:free", custom.resolvedModelId)
        assertEquals("https://openrouter.ai/api/v1", custom.telemetryProvider)
    }
}
