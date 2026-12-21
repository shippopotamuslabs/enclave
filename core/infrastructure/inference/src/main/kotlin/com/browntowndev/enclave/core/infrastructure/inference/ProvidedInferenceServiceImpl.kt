package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.PROVIDED_INFERENCE_PROXY_FUNCTION
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resumeWithException

/**
 * Provided (ENC-1148) inference client: POSTs a Chat-Completions-shaped
 * streaming request to the Enclave inference proxy with the Firebase ID
 * token as bearer and only the catalog [catalogModelId] — never a BYOK
 * apiKey/baseUrl/headers. Consumes SSE incrementally (line-at-a-time from
 * the live response source), preserving content, reasoning, and
 * tool_call deltas. Cancellation cancels the in-flight OkHttp call.
 * Implements [RustCompatibleInferenceService] so the factory wraps it in
 * the Rust loop exactly like BYOK services; `sendPrompt` stays unsupported.
 *
 * Thin orchestration only (ENC-1148): request building lives in
 * [ProvidedRequestMapper], SSE parsing/assembly in [ProvidedSseParser].
 */
class ProvidedInferenceServiceImpl(
    private val catalogModelId: String,
    private val modelType: ModelType,
    private val tokenPort: ProvidedInferenceTokenPort,
    private val endpointPort: ProvidedEndpointsPort,
    private val loggingPort: LoggingPort,
    private val okHttpClient: OkHttpClient = OkHttpClient(),
) : RustCompatibleInferenceService {
    private val sseParser = ProvidedSseParser(loggingPort)

    override val baseUrl: String? get() = endpointPort.url(PROVIDED_INFERENCE_PROXY_FUNCTION)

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
                endpointPort.url(PROVIDED_INFERENCE_PROXY_FUNCTION)?.takeIf { it.isNotBlank() }
                    ?: throw InferenceModelNotConfiguredException(
                        "Provided inference endpoint is not configured.",
                    )
            val body =
                ProvidedRequestMapper.buildRequestBody(
                    catalogModelId = catalogModelId,
                    sessionMessages = sessionMessages,
                    systemPrompt = systemPrompt,
                    contextSidecars = contextSidecars,
                    availableTools = availableTools,
                    allowToolCall = allowToolCall,
                    options = options,
                )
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
        // Shared cancellable execute (ProvidedHttpSupport); the live
        // response is then consumed incrementally as SSE below.
        val response = ProvidedHttpSupport.executeCall(okHttpClient.newCall(request))
        return response.use { resp ->
            if (!resp.isSuccessful) throw mapHttpError(resp)
            consumeSse(resp, onTextToken, onThinkingToken)
        }
    }

    private suspend fun mapHttpError(response: Response): ProvidedInferenceException {
        val info = ProvidedHttpSupport.readErrorInfo(response, loggingPort, TAG)
        loggingPort.warning(TAG, "Provided inference HTTP ${response.code} code=${info.code}")
        return when {
            response.code == HTTP_UNAUTHORIZED || info.code == "unauthenticated" -> ProvidedInferenceException.Unauthenticated()
            response.code == HTTP_PAYMENT_REQUIRED || info.code == "allowance_exhausted" -> ProvidedInferenceException.AllowanceExhausted()
            response.code == HTTP_FORBIDDEN || info.code == "entitlement_required" || info.code == "key_not_provisioned" ->
                ProvidedInferenceException.EntitlementRequired(info.code.ifBlank { "entitlement_required" })
            response.code == HTTP_TOO_MANY_REQUESTS || info.code == "rate_limited" -> ProvidedInferenceException.RateLimited()
            else -> ProvidedInferenceException.Upstream(response.code, info.code.ifBlank { "upstream_error" })
        }.also { if (info.message.isNotBlank()) loggingPort.debug(TAG, "Provided inference error: ${info.message}") }
    }

    private suspend fun consumeSse(
        response: Response,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
    ): AgentModelTurnResult {
        val source = response.body.source()
        val state = ProvidedSseParser.SseState()
        try {
            var done = false
            while (!done) {
                val line = readSseLine(response, source) ?: break
                done = sseParser.processSseLine(line, state, onTextToken, onThinkingToken)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw ProvidedInferenceException.StreamEndedUnexpectedly(e)
        }
        return sseParser.run { state.toResult() }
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

    private companion object {
        const val TAG = "ProvidedInference"
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_PAYMENT_REQUIRED = 402
        const val HTTP_FORBIDDEN = 403
        const val HTTP_TOO_MANY_REQUESTS = 429
    }
}
