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
import kotlinx.coroutines.flow.Flow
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
                    promptInputs =
                        ProvidedPromptInputs(
                            sessionMessages = sessionMessages,
                            systemPrompt = systemPrompt,
                            contextSidecars = contextSidecars,
                        ),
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
            sseParser.consumeSse(resp, onTextToken, onThinkingToken)
        }
    }

    private suspend fun mapHttpError(response: Response): ProvidedInferenceException {
        val info = ProvidedHttpSupport.readErrorInfo(response, loggingPort, TAG)
        loggingPort.warning(TAG, "Provided inference HTTP ${response.code} code=${info.code}")
        return when (info.kind) {
            ProvidedHttpErrorKind.UNAUTHENTICATED -> ProvidedInferenceException.Unauthenticated()
            ProvidedHttpErrorKind.ALLOWANCE_EXHAUSTED -> ProvidedInferenceException.AllowanceExhausted()
            ProvidedHttpErrorKind.ENTITLEMENT_REQUIRED ->
                ProvidedInferenceException.EntitlementRequired(info.code.ifBlank { "entitlement_required" })

            ProvidedHttpErrorKind.RATE_LIMITED -> ProvidedInferenceException.RateLimited()
            ProvidedHttpErrorKind.UPSTREAM ->
                ProvidedInferenceException.Upstream(response.code, info.code.ifBlank { "upstream_error" })
        }.also { if (info.message.isNotBlank()) loggingPort.debug(TAG, "Provided inference error: ${info.message}") }
    }

    private companion object {
        const val TAG = "ProvidedInference"
    }
}
