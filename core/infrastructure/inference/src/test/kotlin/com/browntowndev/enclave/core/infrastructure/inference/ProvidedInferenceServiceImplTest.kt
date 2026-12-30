package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class ProvidedInferenceServiceImplTest {
    private val telemetry = FakeTelemetry()
    private var capturedRequest: Request? = null
    private var capturedBody: String? = null

    private fun serviceWith(
        code: Int = 200,
        body: ResponseBody,
        token: String? = "test-id-token",
    ): ProvidedInferenceServiceImpl {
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
        return ProvidedInferenceServiceImpl(
            catalogModelId = "openai/gpt-5",
            modelType = ModelType.MAIN,
            tokenPort = FakeProvidedInferenceTokenPort(token),
            endpointPort = FakeProvidedEndpointsPort(),
            telemetry = telemetry,
            okHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
        )
    }

    private fun messages() = listOf(AgentLoopMessage(id = "m1", role = Role.USER, content = "hi"))

    private fun sseBody(text: String): ResponseBody = text.toResponseBody("text/event-stream".toMediaType())

    @Test
    fun `exposes catalog model slug and sanitized proxy provider`() {
        val service = serviceWith(body = sseBody(""))
        assertEquals("openai/gpt-5", service.resolvedModelId)
        assertEquals("https://example.test/inferenceProxy", service.telemetryProvider)
    }

    @Test
    fun `streams content and tool_call deltas incrementally and handles terminal usage chunk`() =
        runBlocking {
            val source = BlockingSource()
            val service = serviceWith(body = source.asResponseBody())
            val tokens = mutableListOf<String>()
            val firstToken = CountDownLatch(1)
            val deferred =
                async(Dispatchers.Default) {
                    service.completeSingleTurn(
                        sessionMessages = messages(),
                        systemPrompt = "sys",
                        contextSidecars = null,
                        availableTools = emptyList(),
                        allowToolCall = true,
                        onTextToken = { chunk ->
                            tokens += chunk
                            firstToken.countDown()
                        },
                        onThinkingToken = {},
                        options = GenerationOptions(reasoningBudget = 0),
                    )
                }
            source.offer(
                """data: {"choices":[{"delta":{"content":"Hel"},"finish_reason":null}]}""" + "\n",
            )
            if (!firstToken.await(5, TimeUnit.SECONDS)) {
                source.offerEof()
                val ex = runCatching { withTimeout(5_000) { deferred.await() } }.exceptionOrNull()
                throw AssertionError("first token never arrived; childActive=${deferred.isActive} childError=$ex")
            }
            assertEquals(listOf("Hel"), tokens)
            source.offer(
                """data: {"choices":[{"delta":{"content":"lo","tool_calls":[{"index":0,"id":"call_1","function":{"name":"web_search","arguments":"{\"q\":"}}]},"finish_reason":null}]}""" +
                    "\n",
            )
            source.offer(
                """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\"cats\"}"}}]},"finish_reason":"tool_calls"}]}""" +
                    "\n",
            )
            source.offer("""data: {"choices":[],"usage":{"prompt_tokens":3,"completion_tokens":5}}""" + "\n")
            source.offer("data: [DONE]\n")
            source.offerEof()

            val result = withTimeout(5_000) { deferred.await() }
            assertEquals("Hello", result.assistantText)
            assertEquals(1, result.toolCalls.size)
            assertEquals("call_1", result.toolCalls[0].id)
            assertEquals("web_search", result.toolCalls[0].name)
            assertEquals("""{"q":"cats"}""", result.toolCalls[0].argumentsJson)
            assertEquals(AgentFinishReason.ToolUse, result.finishReason)

            // Request carries only the Firebase bearer + catalog model id.
            assertEquals("Bearer test-id-token", capturedRequest?.header("Authorization"))
            val body = capturedBody.orEmpty()
            assertTrue(body.contains(""""model":"openai/gpt-5""""), body)
            assertTrue(body.contains(""""stream":true"""), body)
            assertTrue(!body.contains("apiKey") && !body.contains("api_key"), body)
            // ENC-1294: the proxy turn ran inside one PROXY_REQUEST span.
            assertEquals(listOf(SpanKind.PROXY_REQUEST), telemetry.tracedSpans.map { it.kind })
        }

    @Test
    fun `delta-less terminal length chunk maps to MaxTokens with and without DONE`() =
        runBlocking {
            for (withDone in listOf(true, false)) {
                val bodyText =
                    """data: {"choices":[{"delta":{"content":"partial"},"finish_reason":null}]}""" + "\n" +
                        """data: {"choices":[{"finish_reason":"length"}]}""" + "\n" +
                        if (withDone) "data: [DONE]\n" else ""
                val service = serviceWith(body = sseBody(bodyText))
                val result =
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
                assertEquals("partial", result.assistantText, "withDone=$withDone")
                assertEquals(AgentFinishReason.MaxTokens, result.finishReason, "withDone=$withDone")
            }
        }

    @Test
    fun `malformed choices and delta shapes are skipped without crashing the turn`() =
        runBlocking {
            val bodyText =
                """data: {"choices":null}""" + "\n" +
                    """data: {"choices":[{"delta":null,"finish_reason":null}]}""" + "\n" +
                    """data: {"choices":[{"delta":{"content":{"x":1},"tool_calls":[42,{"index":0,"id":"c1","function":{"name":"web_search","arguments":"{}"}}]},"finish_reason":"tool_calls"}]}""" + "\n" +
                    "data: [DONE]\n"
            val service = serviceWith(body = sseBody(bodyText))
            val result =
                service.completeSingleTurn(
                    sessionMessages = messages(),
                    systemPrompt = "",
                    contextSidecars = null,
                    availableTools = emptyList(),
                    allowToolCall = true,
                    onTextToken = {},
                    onThinkingToken = {},
                    options = GenerationOptions(reasoningBudget = 0),
                )
            assertEquals(1, result.toolCalls.size)
            assertEquals("web_search", result.toolCalls[0].name)
            assertEquals(AgentFinishReason.ToolUse, result.finishReason)
        }

    @Test
    fun `index-less tool_call continuations append to the same streamed call`() =
        runBlocking {
            val bodyText =
                """data: {"choices":[{"delta":{"tool_calls":[{"id":"call_1","function":{"name":"web_search","arguments":"{\"q\":"}}]},"finish_reason":null}]}""" + "\n" +
                    """data: {"choices":[{"delta":{"tool_calls":[{"function":{"arguments":"\"cats\"}"}}]},"finish_reason":"tool_calls"}]}""" + "\n" +
                    "data: [DONE]\n"
            val service = serviceWith(body = sseBody(bodyText))
            val result =
                service.completeSingleTurn(
                    sessionMessages = messages(),
                    systemPrompt = "",
                    contextSidecars = null,
                    availableTools = emptyList(),
                    allowToolCall = true,
                    onTextToken = {},
                    onThinkingToken = {},
                    options = GenerationOptions(reasoningBudget = 0),
                )
            assertEquals(1, result.toolCalls.size)
            assertEquals("call_1", result.toolCalls[0].id)
            assertEquals("""{"q":"cats"}""", result.toolCalls[0].argumentsJson)
        }

    @Test
    fun `maps proxy HTTP errors to distinct typed errors`() {
        val cases =
            listOf(
                Triple(401, "unauthenticated", ProvidedInferenceException.Unauthenticated::class),
                Triple(403, "entitlement_required", ProvidedInferenceException.EntitlementRequired::class),
                Triple(403, "provided_key_not_provisioned", ProvidedInferenceException.KeyNotProvisioned::class),
                Triple(403, "key_not_provisioned", ProvidedInferenceException.KeyNotProvisioned::class),
                Triple(402, "allowance_exceeded", ProvidedInferenceException.AllowanceExhausted::class),
                Triple(402, "allowance_exhausted", ProvidedInferenceException.AllowanceExhausted::class),
                Triple(429, "rate_limited", ProvidedInferenceException.RateLimited::class),
                Triple(404, "provided_model_not_found", ProvidedInferenceException.Upstream::class),
                Triple(401, "provided_upstream_error", ProvidedInferenceException.Upstream::class),
                Triple(403, "provided_upstream_error", ProvidedInferenceException.Upstream::class),
                Triple(402, "provided_upstream_error", ProvidedInferenceException.Upstream::class),
                Triple(429, "provided_upstream_error", ProvidedInferenceException.Upstream::class),
            )
        for ((status, code, expectedType) in cases) {
            val service =
                serviceWith(
                    code = status,
                    body = sseBody("""{"error":{"code":"$code","message":"m"}}"""),
                )
            val thrown =
                runBlocking {
                    runCatching {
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
                    }.exceptionOrNull()
                }
            assertTrue(
                expectedType.isInstance(thrown),
                "status=$status code=$code expected ${expectedType.simpleName} but was $thrown",
            )
        }
    }

    @Test
    fun `throws StreamEndedUnexpectedly on EOF before finish signal`() =
        runBlocking {
            val service =
                serviceWith(
                    body = sseBody("""data: {"choices":[{"delta":{"content":"x"},"finish_reason":null}]}""" + "\n"),
                )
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
                        options = GenerationOptions(reasoningBudget = 0),
                    )
                }.exceptionOrNull()
            assertTrue(thrown is ProvidedInferenceException.StreamEndedUnexpectedly, "was $thrown")
        }

    @Test
    fun `cancelling the collector closes the in-flight response source`() =
        runBlocking {
            val source = BlockingSource()
            val service = serviceWith(body = source.asResponseBody())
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
            source.offer(
                """data: {"choices":[{"delta":{"content":"Hel"},"finish_reason":null}]}""" + "\n",
            )
            if (!firstToken.await(5, TimeUnit.SECONDS)) {
                source.offerEof()
                val ex = runCatching { withTimeout(5_000) { deferred.await() } }.exceptionOrNull()
                throw AssertionError("first token never arrived; childActive=${deferred.isActive} childError=$ex")
            }
            deferred.cancel()
            // Cancellation must close the body promptly; EOF backstop only
            // unblocks the fake producer so a failure cannot hang the suite.
            val closedBeforeEof = source.awaitClosed(2, TimeUnit.SECONDS)
            source.offerEof()
            val thrown = runCatching { withTimeout(5_000) { deferred.await() } }.exceptionOrNull()
            // Deferred.await on a cancelled deferred itself throws; accept either
            // cancellation surfacing form, but the source must be closed.
            assertTrue(closedBeforeEof, "cancel must close the response source")
            assertTrue(
                thrown is CancellationException || deferred.isCancelled,
                "expected cancellation, was $thrown",
            )
        }

    /** Queue-backed SSE source: producer offers chunks; close() unblocks reads. */
    private class BlockingSource : Source {
        private companion object {
            // LinkedBlockingQueue rejects null elements; empty array is EOF.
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
