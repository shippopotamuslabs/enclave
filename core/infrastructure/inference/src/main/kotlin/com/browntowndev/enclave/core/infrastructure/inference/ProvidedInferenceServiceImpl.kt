package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceEndpointPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.infrastructure.inference.wire.metadata
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resumeWithException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

/**
 * Provided (ENC-1148) inference client: POSTs a Chat-Completions-shaped
 * streaming request to the Enclave inference proxy with the Firebase ID
 * token as bearer and only the catalog [catalogModelId] — never a BYOK
 * apiKey/baseUrl/headers. Consumes SSE incrementally (line-at-a-time from
 * the live response source), preserving content, reasoning, and
 * tool_call deltas. Cancellation cancels the in-flight OkHttp call.
 * Implements [RustCompatibleInferenceService] so the factory wraps it in
 * the Rust loop exactly like BYOK services; `sendPrompt` stays unsupported.
 */
class ProvidedInferenceServiceImpl(
    private val catalogModelId: String,
    private val modelType: ModelType,
    private val tokenPort: ProvidedInferenceTokenPort,
    private val endpointPort: ProvidedInferenceEndpointPort,
    private val loggingPort: LoggingPort,
    private val okHttpClient: OkHttpClient = OkHttpClient(),
) : RustCompatibleInferenceService {
    override val baseUrl: String? get() = endpointPort.endpointUrl()

    override fun sendPrompt(
        prompt: String,
        closeConversation: Boolean,
    ): Flow<InferenceEvent> =
        error("sendPrompt not supported; ProvidedInferenceServiceImpl is wrapped by RustLoopInferenceService")

    override fun sendPrompt(
        prompt: String,
        options: GenerationOptions,
        closeConversation: Boolean,
    ): Flow<InferenceEvent> =
        error("sendPrompt not supported; ProvidedInferenceServiceImpl is wrapped by RustLoopInferenceService")

    override suspend fun setHistory(messages: List<ChatMessage>) = Unit

    override suspend fun closeSession() = Unit

    override suspend fun completeSingleTurn(
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        contextSidecars: String?,
        availableTools: List<ToolDefinition>,
        allowToolCall: Boolean,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
        options: GenerationOptions,
        onLifecycleEvent: suspend (InferenceEvent) -> Unit,
    ): AgentModelTurnResult {
        loggingPort.debug(TAG, "Provided turn modelType=$modelType model=$catalogModelId")
        try {
            val idToken =
                tokenPort.idToken()?.takeIf { it.isNotBlank() }
                    ?: throw ProvidedInferenceException.Unauthenticated()
            val endpoint =
                endpointPort.endpointUrl()?.takeIf { it.isNotBlank() }
                    ?: throw InferenceModelNotConfiguredException(
                        "Provided inference endpoint is not configured.",
                    )
            val body = buildRequestBody(sessionMessages, systemPrompt, contextSidecars, availableTools, allowToolCall, options)
            val request =
                Request
                    .Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $idToken")
                    .header("Accept", "text/event-stream")
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
            return streamTurn(request, onTextToken, onThinkingToken)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ProvidedInferenceException) {
            throw e
        } catch (e: InferenceModelNotConfiguredException) {
            throw e
        } catch (e: IOException) {
            throw ProvidedInferenceException.StreamEndedUnexpectedly(e)
        }
    }

    private suspend fun streamTurn(
        request: Request,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
    ): AgentModelTurnResult {
        val call = okHttpClient.newCall(request)
        val response =
            withContext(Dispatchers.IO) {
                // Continuation cancellation fires immediately (unlike Job
                // completion handlers): cancelling the collector cancels
                // the in-flight call and unblocks execute.
                suspendCancellableCoroutine<Response> { cont ->
                    cont.invokeOnCancellation { call.cancel() }
                    try {
                        if (cont.isActive) cont.resume(call.execute()) {}
                    } catch (e: Throwable) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                }
            }
        return response.use { resp ->
            if (!resp.isSuccessful) throw mapHttpError(resp)
            consumeSse(resp, onTextToken, onThinkingToken)
        }
    }

    private fun mapHttpError(response: Response): ProvidedInferenceException {
        var code = ""
        var message = ""
        runCatching {
            val text = response.body?.string().orEmpty()
            if (text.isNotBlank()) {
                val error = Json.parseToJsonElement(text).jsonObject["error"]?.jsonObject
                code = error?.get("code")?.jsonPrimitive?.contentOrNull.orEmpty()
                message = error?.get("message")?.jsonPrimitive?.contentOrNull.orEmpty()
            }
        }
        loggingPort.warning(TAG, "Provided inference HTTP ${response.code} code=$code")
        return when {
            response.code == HTTP_UNAUTHORIZED || code == "unauthenticated" -> ProvidedInferenceException.Unauthenticated()
            response.code == HTTP_PAYMENT_REQUIRED || code == "allowance_exhausted" -> ProvidedInferenceException.AllowanceExhausted()
            response.code == HTTP_FORBIDDEN || code == "entitlement_required" || code == "key_not_provisioned" ->
                ProvidedInferenceException.EntitlementRequired(code.ifBlank { "entitlement_required" })
            response.code == HTTP_TOO_MANY_REQUESTS || code == "rate_limited" -> ProvidedInferenceException.RateLimited()
            else -> ProvidedInferenceException.Upstream(response.code, code.ifBlank { "upstream_error" })
        }.also { if (message.isNotBlank()) loggingPort.debug(TAG, "Provided inference error: $message") }
    }

    private class SseState {
        val text = StringBuilder()
        val reasoning = StringBuilder()
        val toolCalls = mutableMapOf<Int, TrackedToolCall>()
        var finishReason: String? = null
        var sawDone = false
    }

    private suspend fun consumeSse(
        response: Response,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
    ): AgentModelTurnResult {
        val source = response.body.source()
        val state = SseState()
        try {
            var done = false
            while (!done) {
                val line = readSseLine(response, source) ?: break
                done = processSseLine(line, state, onTextToken, onThinkingToken)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw ProvidedInferenceException.StreamEndedUnexpectedly(e)
        }
        return state.toResult()
    }

    /**
     * Blocking read on IO, one SSE line at a time (no full buffering).
     * Cancellation handler closes the body immediately, unblocking the
     * read instead of waiting for job completion.
     */
    private suspend fun readSseLine(
        response: Response,
        source: okio.BufferedSource,
    ): String? =
        withContext(Dispatchers.IO) {
            suspendCancellableCoroutine<String?> { cont ->
                cont.invokeOnCancellation {
                    runCatching { response.body.close() }
                    runCatching { response.close() }
                }
                try {
                    if (cont.isActive) cont.resume(source.readUtf8Line()) {}
                } catch (e: Throwable) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
            }
        }

    /** Returns true when the stream is finished ([DONE] seen). */
    private suspend fun processSseLine(
        line: String,
        state: SseState,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
    ): Boolean {
        val payload = line.trim().removePrefix("data:").trim()
        if (!line.trim().startsWith("data:") || payload.isEmpty()) return false
        if (payload == "[DONE]") {
            state.sawDone = true
            return true
        }
        val chunk = parseChunk(payload) ?: return false
        // Terminal usage chunk: choices empty/absent, usage present.
        // Server-side metering settles from the same stream; the client
        // only needs deltas + finish signal, so usage is acknowledged.
        val choices = chunk["choices"]?.jsonArray
        val delta = choices?.firstOrNull()?.jsonObject?.get("delta")?.jsonObject ?: return false
        delta["content"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { chunkText ->
            state.text.append(chunkText)
            onTextToken(chunkText)
        }
        val reasoningText =
            delta["reasoning_content"]?.jsonPrimitive?.contentOrNull
                ?: delta["reasoning"]?.jsonPrimitive?.contentOrNull
        if (!reasoningText.isNullOrEmpty()) {
            state.reasoning.append(reasoningText)
            onThinkingToken(reasoningText)
        }
        delta["tool_calls"]?.jsonArray?.forEach { element ->
            applyToolCallDelta(element, state.toolCalls)
        }
        choices
            .firstOrNull()
            ?.jsonObject
            ?.get("finish_reason")
            ?.jsonPrimitive
            ?.contentOrNull
            ?.let { state.finishReason = it }
        return false
    }

    private fun parseChunk(payload: String): JsonObject? =
        try {
            Json.parseToJsonElement(payload).jsonObject
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loggingPort.debug(TAG, "Skipping malformed SSE chunk: ${e.message}")
            null
        }

    private fun applyToolCallDelta(
        element: kotlinx.serialization.json.JsonElement,
        toolCalls: MutableMap<Int, TrackedToolCall>,
    ) {
        val obj = runCatching { element.jsonObject }.getOrNull() ?: return
        val index = obj["index"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: toolCalls.size
        val tracked = toolCalls.getOrPut(index) { TrackedToolCall() }
        obj["id"]?.jsonPrimitive?.contentOrNull?.let { tracked.id = it }
        val fn = obj["function"]?.jsonObject
        fn?.get("name")?.jsonPrimitive?.contentOrNull?.let { tracked.name = it }
        fn?.get("arguments")?.jsonPrimitive?.contentOrNull?.let { tracked.arguments.append(it) }
    }

    private suspend fun SseState.toResult(): AgentModelTurnResult {
        if (!currentCoroutineContext().isActive) {
            throw CancellationException("Provided inference cancelled")
        }
        if (finishReason == null && !sawDone) {
            throw ProvidedInferenceException.StreamEndedUnexpectedly()
        }
        val calls =
            toolCalls.entries.sortedBy { it.key }.mapNotNull { (_, tracked) ->
                tracked.name?.let { name ->
                    AgentRawToolCall(id = tracked.id, name = name, argumentsJson = tracked.arguments.toString())
                }
            }
        return AgentModelTurnResult(
            assistantText = text.toString().takeIf { it.isNotBlank() },
            toolCalls = calls,
            finishReason =
                when {
                    calls.isNotEmpty() -> AgentFinishReason.ToolUse
                    finishReason == "length" -> AgentFinishReason.MaxTokens
                    finishReason.isNullOrBlank() || finishReason == "stop" -> AgentFinishReason.Stop
                    else -> AgentFinishReason.Other(finishReason ?: "unknown")
                },
            providerReasoningContent = reasoning.toString().takeIf { it.isNotBlank() },
        )
    }

    private fun buildRequestBody(
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        contextSidecars: String?,
        availableTools: List<ToolDefinition>,
        allowToolCall: Boolean,
        options: GenerationOptions,
    ): JsonObject =
        buildJsonObject {
            put("model", catalogModelId)
            put("stream", true)
            put(
                "messages",
                buildJsonArray {
                    if (systemPrompt.isNotBlank()) {
                        add(buildJsonObject { put("role", "system"); put("content", systemPrompt) })
                    }
                    if (!contextSidecars.isNullOrBlank()) {
                        add(buildJsonObject { put("role", "system"); put("content", contextSidecars) })
                    }
                    sessionMessages.forEach { message -> add(message.toWireJson(options)) }
                },
            )
            if (allowToolCall && availableTools.isNotEmpty()) {
                put(
                    "tools",
                    buildJsonArray {
                        availableTools.forEach { tool ->
                            add(
                                buildJsonObject {
                                    put("type", "function")
                                    putJsonObject("function") {
                                        put("name", tool.name)
                                        if (tool.description.isNotBlank()) put("description", tool.description)
                                        runCatching { put("parameters", Json.parseToJsonElement(tool.parametersJson)) }
                                    }
                                },
                            )
                        }
                    },
                )
                put("tool_choice", "auto")
            }
            if (!options.temperatureDisabled) options.temperature?.let { put("temperature", it.toDouble()) }
            if (!options.topPDisabled) options.topP?.let { put("top_p", it.toDouble()) }
            if (!options.maxTokensDisabled) options.maxTokens?.let { put("max_tokens", it) }
        }

    private fun AgentLoopMessage.toWireJson(options: GenerationOptions): JsonObject {
        val meta = metadata()
        return buildJsonObject {
            when {
                meta.toolCallId != null -> {
                    put("role", "tool")
                    put("tool_call_id", meta.toolCallId)
                    put("content", content.ifBlank { "{}" })
                }
                meta.isEngineInternal -> {
                    val wireText = EngineInternalMessageMapper.formatForProviderWire(content)
                    put("role", "system")
                    put("content", wireText)
                }
                role == Role.ASSISTANT -> {
                    put("role", "assistant")
                    var hasBody = content.isNotBlank()
                    if (hasBody) put("content", content)
                    val keptCalls = meta.rawToolCalls.filter { !it.id.isNullOrBlank() }
                    hasBody = hasBody || keptCalls.isNotEmpty()
                    if (keptCalls.isNotEmpty()) {
                        put(
                            "tool_calls",
                            buildJsonArray {
                                keptCalls.forEach { call ->
                                    add(
                                        buildJsonObject {
                                            put("id", call.id)
                                            put("type", "function")
                                            putJsonObject("function") {
                                                put("name", call.name)
                                                put("arguments", call.argumentsJson)
                                            }
                                        },
                                    )
                                }
                            },
                        )
                    }
                    if (options.includeReasoningContentOnRequest) {
                        meta.providerReasoningContent?.let { put("reasoning_content", it) }
                    }
                    if (!hasBody) put("content", "")
                }
                role == Role.SYSTEM -> {
                    put("role", "system")
                    put("content", content)
                }
                else -> {
                    put("role", "user")
                    put("content", content)
                }
            }
        }
    }

    private class TrackedToolCall(
        var id: String? = null,
        var name: String? = null,
        val arguments: StringBuilder = StringBuilder(),
    )

    private companion object {
        const val TAG = "ProvidedInference"
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_PAYMENT_REQUIRED = 402
        const val HTTP_FORBIDDEN = 403
        const val HTTP_TOO_MANY_REQUESTS = 429
    }
}
