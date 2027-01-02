package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.SpanKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.math.BigDecimal
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class GatewayInferenceServiceImplTest {
    private val telemetry = FakeTelemetry()
    private var capturedRequest: Request? = null
    private var capturedBody: String? = null

    private fun clientReturning(
        code: Int = 200,
        body: ResponseBody,
    ): OkHttpClient {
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
        return OkHttpClient.Builder().addInterceptor(interceptor).build()
    }

    private fun providedService(
        code: Int = 200,
        body: ResponseBody,
        token: String? = "test-id-token",
        gatewayUrl: String? = "https://example.test/inferenceGateway",
        decryptImageBytes: ((ByteArray) -> ByteArray?)? = null,
    ): GatewayInferenceServiceImpl =
        GatewayInferenceServiceImpl(
            identity = GatewayIdentity.Provided,
            modelId = "openai/gpt-5",
            modelType = ModelType.MAIN,
            decryptImageBytes = decryptImageBytes,
            tokenPort = FakeProvidedInferenceTokenPort(token),
            endpointPort = FakeProvidedEndpointsPort(gatewayUrl = gatewayUrl),
            telemetry = telemetry,
            okHttpClient = clientReturning(code, body),
        )

    private fun byokService(
        code: Int = 200,
        body: ResponseBody,
        token: String? = "test-id-token",
        provider: ApiProvider = ApiProvider.OPENAI,
        modelId: String = "gpt-5",
        gatewayUrl: String? = "https://example.test/inferenceGateway",
        providerBaseUrl: String? = null,
    ): GatewayInferenceServiceImpl =
        GatewayInferenceServiceImpl(
            identity =
                GatewayIdentity.Vaulted(
                    credentialId = "cred-42",
                    provider = provider,
                    providerBaseUrl = providerBaseUrl,
                ),
            modelId = modelId,
            modelType = ModelType.MAIN,
            tokenPort = FakeProvidedInferenceTokenPort(token),
            endpointPort = FakeProvidedEndpointsPort(gatewayUrl = gatewayUrl),
            telemetry = FakeTelemetry(),
            okHttpClient = clientReturning(code, body),
        )

    private fun messages() = listOf(AgentLoopMessage(id = "m1", role = Role.USER, content = "hi"))

    private fun sseBody(text: String): ResponseBody = text.toResponseBody("text/event-stream".toMediaType())

    private fun events(vararg jsonEvents: String): String =
        jsonEvents.joinToString(separator = "") { event ->
            val type = """"type":"([^"]+)"""".toRegex().find(event)?.groupValues?.get(1).orEmpty()
            "event: $type\ndata: $event\n\n"
        }

    private suspend fun runTurn(service: GatewayInferenceServiceImpl) =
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

    private val stopSse =
        events(
            """{"type":"text_delta","text":"Hello"}""",
            """{"type":"done","finishReason":"stop"}""",
        )

    @Test
    fun `Provided turn streams normalized events and posts without credentialId`() =
        runBlocking {
            val service = providedService(body = sseBody(stopSse))

            val result =
                service.completeSingleTurn(
                    sessionMessages = messages(),
                    systemPrompt = "sys",
                    contextSidecars = "sidecar",
                    availableTools = emptyList(),
                    allowToolCall = false,
                    onTextToken = {},
                    onThinkingToken = {},
                    options = GenerationOptions(reasoningBudget = 0),
                )

            assertEquals("Hello", result.assistantText)
            assertEquals(AgentFinishReason.Stop, result.finishReason)
            assertEquals("https://example.test/inferenceGateway", capturedRequest?.url.toString())
            assertEquals("Bearer test-id-token", capturedRequest?.header("Authorization"))
            val body = capturedBody.orEmpty()
            assertTrue(body.contains(""""model":"openai/gpt-5""""), body)
            assertTrue(body.contains(""""stream":true"""), body)
            assertTrue(body.contains(""""systemPrompt":"sys""""), body)
            assertTrue(body.contains(""""volatileContext":"sidecar""""), body)
            assertTrue(!body.contains("credentialId"), body)
            assertTrue(!body.contains("apiKey") && !body.contains("api_key"), body)
            // ENC-1294: the gateway turn ran inside one PROXY_REQUEST span.
            assertEquals(listOf(SpanKind.PROXY_REQUEST), telemetry.tracedSpans.map { it.kind })
        }

    @Test
    fun `BYOK turn posts credentialId flat on the boundary without any key`() =
        runBlocking {
            val service = byokService(body = sseBody(stopSse))

            val result = runTurn(service)

            assertEquals("Hello", result.assistantText)
            assertEquals(AgentFinishReason.Stop, result.finishReason)
            assertEquals("https://example.test/inferenceGateway", capturedRequest?.url.toString())
            val body = capturedBody.orEmpty()
            assertTrue(body.contains(""""credentialId":"cred-42""""), body)
            assertTrue(body.contains(""""model":"gpt-5""""), body)
            assertTrue(!body.contains(""""path""""), body)
            assertTrue(!body.contains("apiKey") && !body.contains("api_key"), body)
        }

    @Test
    fun `tool calling end to end carries thought signature usage and cost into the result`() =
        runBlocking {
            val bodyText =
                events(
                    """{"type":"thinking_delta","text":"let me check"}""",
                    """{"type":"tool_call_delta","index":0,"id":"call_1","name":"web_search","argumentsDelta":"{\"q\":"}""",
                    """{"type":"tool_call_delta","index":0,"argumentsDelta":"\"cats\"}"}""",
                    """{"type":"tool_call","id":"call_1","name":"web_search","arguments":"{\"q\":\"cats\"}","thoughtSignature":"sig-1"}""",
                    """{"type":"usage","usage":{"inputTokens":3,"outputTokens":5,"cachedTokens":1,"reasoningTokens":2,"costUsd":0.0015}}""",
                    """{"type":"done","finishReason":"tool_use","resolvedModelId":"openai/gpt-5"}""",
                )
            val service = providedService(body = sseBody(bodyText))
            val thoughts = mutableListOf<String>()

            val result =
                service.completeSingleTurn(
                    sessionMessages = messages(),
                    systemPrompt = "",
                    contextSidecars = null,
                    availableTools = emptyList(),
                    allowToolCall = true,
                    onTextToken = {},
                    onThinkingToken = { thoughts += it },
                    options = GenerationOptions(reasoningBudget = 0),
                )

            assertEquals(listOf("let me check"), thoughts)
            assertEquals("let me check", result.providerReasoningContent)
            assertEquals(1, result.toolCalls.size)
            assertEquals("call_1", result.toolCalls[0].id)
            assertEquals("web_search", result.toolCalls[0].name)
            assertEquals("""{"q":"cats"}""", result.toolCalls[0].argumentsJson)
            assertEquals("sig-1", result.toolCalls[0].thoughtSignature)
            assertEquals(AgentFinishReason.ToolUse, result.finishReason)
            assertEquals("openai/gpt-5", result.resolvedModelId)
            assertEquals(3, result.usage?.inputTokens)
            assertEquals(5, result.usage?.outputTokens)
            assertEquals(1, result.usage?.cacheReadInputTokens)
            assertEquals(2, result.usage?.reasoningTokens)
            assertEquals(BigDecimal("0.0015"), result.usage?.reportedCostUsd)
        }

    @Test
    fun `Anthropic and Google BYOK turns run through the gateway`() =
        runBlocking {
            val anthropic =
                byokService(body = sseBody(stopSse), provider = ApiProvider.ANTHROPIC, modelId = "claude-sonnet-4-5")
            assertEquals("Hello", runTurn(anthropic).assistantText)
            assertTrue(capturedBody.orEmpty().contains(""""credentialId":"cred-42""""), capturedBody)

            val google =
                byokService(body = sseBody(stopSse), provider = ApiProvider.GOOGLE, modelId = "gemini-2.5-pro")
            assertEquals("Hello", runTurn(google).assistantText)
            assertTrue(capturedBody.orEmpty().contains(""""model":"gemini-2.5-pro""""), capturedBody)
        }

    @Test
    fun `HTTP errors classify strictly by code with the Provided versus BYOK distinction`() =
        runBlocking {
            suspend fun providedError(
                status: Int,
                code: String,
            ): Throwable {
                val service =
                    providedService(code = status, body = sseBody(errorBody(code)))
                return runCatching { runTurn(service) }.exceptionOrNull()
                    ?: error("expected failure for $status/$code")
            }

            suspend fun byokError(
                status: Int,
                code: String,
            ): Throwable {
                val service = byokService(code = status, body = sseBody(errorBody(code)))
                return runCatching { runTurn(service) }.exceptionOrNull()
                    ?: error("expected failure for $status/$code")
            }

            // Provided maps its own billing/key codes.
            assertTrue(providedError(402, "allowance_exceeded") is ProvidedInferenceException.AllowanceExhausted)
            assertTrue(providedError(403, "provided_key_not_provisioned") is ProvidedInferenceException.KeyNotProvisioned)
            assertTrue(providedError(401, "unauthenticated") is ProvidedInferenceException.Unauthenticated)
            assertTrue(providedError(403, "entitlement_required") is ProvidedInferenceException.EntitlementRequired)
            assertTrue(providedError(429, "rate_limited") is ProvidedInferenceException.RateLimited)
            val providedUpstream = providedError(400, "provided_model_not_found")
            assertTrue(providedUpstream is ProvidedInferenceException.Upstream, "$providedUpstream")
            assertEquals("provided_model_not_found", (providedUpstream as ProvidedInferenceException.Upstream).code)

            // BYOK never triggers Provided billing/provisioning copy.
            val byokAllowance = byokError(402, "allowance_exceeded")
            assertTrue(byokAllowance is ProvidedInferenceException.Upstream, "$byokAllowance")
            assertEquals("allowance_exceeded", (byokAllowance as ProvidedInferenceException.Upstream).code)
            val byokKey = byokError(403, "provided_key_not_provisioned")
            assertTrue(byokKey is ProvidedInferenceException.Upstream, "$byokKey")
            assertEquals("provided_key_not_provisioned", (byokKey as ProvidedInferenceException.Upstream).code)

            // BYOK-specific codes keep their exact code in Upstream.
            val rejected = byokError(401, "byok_key_rejected")
            assertTrue(rejected is ProvidedInferenceException.Upstream, "$rejected")
            assertEquals("byok_key_rejected", (rejected as ProvidedInferenceException.Upstream).code)
            val missing = byokError(404, "credential_not_found")
            assertTrue(missing is ProvidedInferenceException.Upstream, "$missing")
            assertEquals("credential_not_found", (missing as ProvidedInferenceException.Upstream).code)

            // Shared gate codes still map on the BYOK branch.
            assertTrue(byokError(401, "unauthenticated") is ProvidedInferenceException.Unauthenticated)
            assertTrue(byokError(403, "entitlement_required") is ProvidedInferenceException.EntitlementRequired)
            assertTrue(byokError(429, "rate_limited") is ProvidedInferenceException.RateLimited)

            // Blank code falls back to each branch's own upstream code.
            val byokBlank = byokError(500, "")
            assertTrue(byokBlank is ProvidedInferenceException.Upstream, "$byokBlank")
            assertEquals("byok_upstream_error", (byokBlank as ProvidedInferenceException.Upstream).code)
            val providedBlank = providedError(500, "")
            assertTrue(providedBlank is ProvidedInferenceException.Upstream, "$providedBlank")
            assertEquals("provided_upstream_error", (providedBlank as ProvidedInferenceException.Upstream).code)
        }

    @Test
    fun `SSE error events map like HTTP errors on both branches`() =
        runBlocking {
            suspend fun sseError(
                byok: Boolean,
                code: String,
            ): Throwable {
                val bodyText = events("""{"type":"error","code":"$code","message":"boom"}""")
                val service =
                    if (byok) {
                        byokService(body = sseBody(bodyText))
                    } else {
                        providedService(body = sseBody(bodyText))
                    }
                return runCatching { runTurn(service) }.exceptionOrNull()
                    ?: error("expected failure for $code")
            }

            assertTrue(sseError(false, "allowance_exceeded") is ProvidedInferenceException.AllowanceExhausted)
            val byokAllowance = sseError(true, "allowance_exceeded")
            assertTrue(byokAllowance is ProvidedInferenceException.Upstream, "$byokAllowance")
            assertEquals("allowance_exceeded", (byokAllowance as ProvidedInferenceException.Upstream).code)
            val upstream = sseError(true, "byok_upstream_error")
            assertTrue(upstream is ProvidedInferenceException.Upstream, "$upstream")
            assertEquals("byok_upstream_error", (upstream as ProvidedInferenceException.Upstream).code)
        }

    @Test
    fun `blank id token throws Unauthenticated without a request on both branches`() =
        runBlocking {
            val byokError =
                runCatching { runTurn(byokService(body = sseBody(""), token = " ")) }.exceptionOrNull()
            assertTrue(byokError is ProvidedInferenceException.Unauthenticated, "$byokError")
            assertEquals(null, capturedRequest)

            val providedError =
                runCatching { runTurn(providedService(body = sseBody(""), token = "")) }.exceptionOrNull()
            assertTrue(providedError is ProvidedInferenceException.Unauthenticated, "$providedError")
            assertEquals(null, capturedRequest)
        }

    @Test
    fun `missing endpoint throws NotConfigured with each branch message`() =
        runBlocking {
            val byokError =
                runCatching { runTurn(byokService(body = sseBody(""), gatewayUrl = null)) }.exceptionOrNull()
            assertTrue(byokError is InferenceModelNotConfiguredException, "$byokError")
            assertEquals("BYOK proxy endpoint is not configured.", byokError?.message)

            val providedError =
                runCatching { runTurn(providedService(body = sseBody(""), gatewayUrl = null)) }.exceptionOrNull()
            assertTrue(providedError is InferenceModelNotConfiguredException, "$providedError")
            assertEquals("Provided inference endpoint is not configured.", providedError?.message)
        }

    @Test
    fun `ineligible BYOK provider throws NotConfigured before malformed metadata can fail the mapper`() =
        runBlocking {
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
                    byokService(body = sseBody(""), provider = ApiProvider.PROVIDED).completeSingleTurn(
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

            val falThrown =
                runCatching {
                    runTurn(byokService(body = sseBody(""), provider = ApiProvider.FAL))
                }.exceptionOrNull()
            assertTrue(falThrown is InferenceModelNotConfiguredException, "$falThrown")
            assertEquals("fal.ai credentials cannot use the BYOK proxy.", falThrown?.message)
        }

    @Test
    fun `sendPrompt stays unsupported with the gateway message`() {
        val service = providedService(body = sseBody(""))
        val thrown =
            runCatching {
                service.sendPrompt("hi", GenerationOptions(reasoningBudget = 0), false)
            }.exceptionOrNull()
        assertTrue(thrown is IllegalStateException, "$thrown")
        assertEquals(
            "sendPrompt not supported; GatewayInferenceServiceImpl is wrapped by RustLoopInferenceService",
            thrown?.message,
        )
    }

    @Test
    fun `baseUrl mirrors the gateway endpoint and identity fields stay sanitized`() {
        assertEquals(
            "https://example.test/inferenceGateway",
            providedService(body = sseBody("")).baseUrl,
        )
        assertEquals(null, providedService(body = sseBody(""), gatewayUrl = null).baseUrl)
        assertEquals("openai/gpt-5", providedService(body = sseBody("")).resolvedModelId)
        assertEquals(
            "https://example.test/inferenceGateway",
            providedService(body = sseBody("")).telemetryProvider,
        )

        val openai = byokService(body = sseBody(""))
        assertEquals("gpt-5", openai.resolvedModelId)
        assertEquals("https://api.openai.com/v1", openai.telemetryProvider)

        val custom =
            byokService(
                body = sseBody(""),
                provider = ApiProvider.OPENROUTER,
                modelId = "nvidia/nemotron-3.5-lightning:free",
                providerBaseUrl = "https://user:pass@openrouter.ai/api/v1/?key=secret#frag",
            )
        assertEquals("nvidia/nemotron-3.5-lightning:free", custom.resolvedModelId)
        assertEquals("https://openrouter.ai/api/v1", custom.telemetryProvider)
    }

    @Test
    fun `EOF before the done event throws StreamEndedUnexpectedly`() =
        runBlocking {
            val bodyText = events("""{"type":"text_delta","text":"partial"}""")
            val service = providedService(body = sseBody(bodyText))
            val thrown = runCatching { runTurn(service) }.exceptionOrNull()
            assertTrue(thrown is ProvidedInferenceException.StreamEndedUnexpectedly, "$thrown")
        }

    @Test
    fun `cancelling the collector closes the in-flight response source`() =
        runBlocking {
            val source = BlockingSource()
            val service = providedService(body = source.asResponseBody())
            val firstToken = CountDownLatch(1)
            val deferred =
                async(Dispatchers.Default) {
                    service.completeSingleTurn(
                        sessionMessages = messages(),
                        systemPrompt = "",
                        contextSidecars = null,
                        availableTools = emptyList(),
                        allowToolCall = false,
                        onTextToken = { firstToken.countDown() },
                        onThinkingToken = {},
                        options = GenerationOptions(reasoningBudget = 0),
                    )
                }
            source.offer("""data: {"type":"text_delta","text":"Hel"}""" + "\n")
            if (!firstToken.await(5, TimeUnit.SECONDS)) {
                source.offerEof()
                val ex = runCatching { withTimeout(5_000) { deferred.await() } }.exceptionOrNull()
                throw AssertionError("first token never arrived; childActive=${deferred.isActive} childError=$ex")
            }
            deferred.cancel()
            val closedBeforeEof = source.awaitClosed(2, TimeUnit.SECONDS)
            source.offerEof()
            val thrown = runCatching { withTimeout(5_000) { deferred.await() } }.exceptionOrNull()
            assertTrue(closedBeforeEof, "cancel must close the response source")
            assertTrue(
                thrown is CancellationException || deferred.isCancelled,
                "expected cancellation, was $thrown",
            )
        }

    @Test
    fun `staged file image resolves to a base64 data part on the request`() =
        runBlocking {
            val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
            val dir = Files.createTempDirectory("gateway-img-test").toFile()
            try {
                val staged = File(dir, "chat-images/pic.png")
                staged.parentFile.mkdirs()
                staged.writeBytes(pngBytes)
                val service = providedService(body = sseBody(stopSse))

                val result =
                    service.completeSingleTurn(
                        sessionMessages = messages(),
                        systemPrompt = "",
                        contextSidecars = null,
                        availableTools = emptyList(),
                        allowToolCall = false,
                        onTextToken = {},
                        onThinkingToken = {},
                        options =
                            GenerationOptions(
                                reasoningBudget = 0,
                                imageUris = listOf(staged.toURI().toString()),
                            ),
                    )

                assertEquals("Hello", result.assistantText)
                val expectedBase64 = Base64.getEncoder().encodeToString(pngBytes)
                val body = capturedBody.orEmpty()
                assertTrue(body.contains(""""data":"$expectedBase64""""), body)
                assertTrue(body.contains(""""mimeType":"image/png""""), body)
            } finally {
                dir.deleteRecursively()
            }
        }

    @Test
    fun `unresolvable staged image fails typed before any request is sent`() =
        runBlocking {
            val service = providedService(body = sseBody(stopSse))
            val thrown =
                runCatching {
                    service.completeSingleTurn(
                        sessionMessages = messages(),
                        systemPrompt = "",
                        contextSidecars = null,
                        availableTools = emptyList(),
                        allowToolCall = false,
                        onTextToken = {},
                        onThinkingToken = {},
                        options =
                            GenerationOptions(
                                reasoningBudget = 0,
                                imageUris = listOf("file:///nonexistent/chat-images/missing.png"),
                            ),
                    )
                }.exceptionOrNull()

            assertTrue(thrown is ProvidedInferenceException.Upstream, "$thrown")
            assertEquals(
                "gateway_image_unresolved",
                (thrown as ProvidedInferenceException.Upstream).code,
            )
            assertEquals(null, capturedRequest)
        }

    @Test
    fun `content uri image fails typed instead of silently dropping to text-only`() =
        runBlocking {
            val service = byokService(body = sseBody(stopSse))
            val thrown =
                runCatching {
                    service.completeSingleTurn(
                        sessionMessages = messages(),
                        systemPrompt = "",
                        contextSidecars = null,
                        availableTools = emptyList(),
                        allowToolCall = false,
                        onTextToken = {},
                        onThinkingToken = {},
                        options =
                            GenerationOptions(
                                reasoningBudget = 0,
                                imageUris = listOf("content://media/external/images/1"),
                            ),
                    )
                }.exceptionOrNull()

            assertTrue(thrown is ProvidedInferenceException.Upstream, "$thrown")
            assertEquals(
                "gateway_image_unresolved",
                (thrown as ProvidedInferenceException.Upstream).code,
            )
            assertEquals(null, capturedRequest)
        }

    /** Queue-backed SSE source: producer offers chunks; close() unblocks reads. */
    private class BlockingSource : Source {
        private companion object {
            val EOF_MARKER = ByteArray(0)
        }

        private val queue = LinkedBlockingQueue<ByteArray>()
        private val closed = CountDownLatch(1)
        private val current = AtomicReference<ByteArray?>()
        private var offset = 0
        private var eof = false

        fun offer(line: String) {
            queue.add(line.toByteArray(Charsets.UTF_8))
        }

        fun offerEof() = queue.add(EOF_MARKER)

        fun awaitClosed(
            timeout: Long,
            unit: TimeUnit,
        ): Boolean = closed.await(timeout, unit)

        fun asResponseBody(): ResponseBody {
            val buffered: BufferedSource = this.buffer()
            return object : ResponseBody() {
                override fun contentType() = "text/event-stream".toMediaType()

                override fun contentLength(): Long = -1

                override fun source(): BufferedSource = buffered
            }
        }

        override fun read(
            sink: Buffer,
            byteCount: Long,
        ): Long {
            if (eof) return -1
            var chunk = current.get()
            if (chunk == null || offset >= chunk.size) {
                chunk =
                    try {
                        queue.take()
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw java.io.IOException("interrupted", e)
                    }
                if (chunk.isEmpty()) {
                    eof = true
                    return -1
                }
                current.set(chunk)
                offset = 0
            }
            val toCopy = minOf(byteCount.toInt(), chunk.size - offset)
            sink.write(chunk, offset, toCopy)
            offset += toCopy
            return toCopy.toLong()
        }

        override fun close() {
            closed.countDown()
            queue.offer(EOF_MARKER)
        }

        override fun timeout(): Timeout = Timeout.NONE
    }
}
