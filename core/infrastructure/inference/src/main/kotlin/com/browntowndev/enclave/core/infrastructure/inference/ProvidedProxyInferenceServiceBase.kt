package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.PROVIDED_INFERENCE_PROXY_FUNCTION
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.SpanAttribute
import com.browntowndev.enclave.domain.model.telemetry.SpanKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryModelId
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

/**
 * Shared turn pipeline for the inference-proxy clients (ENC-942): token
 * resolution, endpoint resolution, Chat-Completions request building via
 * [ProvidedRequestMapper], the bearer/SSE POST, cancellable execution via
 * [ProvidedHttpSupport], and SSE consumption via [ProvidedSseParser].
 *
 * Subclasses keep only their provider-specific seams: the debug log line,
 * the endpoint-missing message, pre-build eligibility validation
 * ([validateProviderEligible] — no-op except BYOK, whose vault-provider
 * check must precede body building exactly as before the extraction), the
 * request-body envelope ([wrapRequestBody] — identity for Provided, the
 * BYOK credential envelope for BYOK proxy), and the HTTP-error mapping
 * ([mapHttpError] — both clients share code-only [mapProxyErrorByCode],
 * with BYOK excluding Provided-only billing/key codes so a provider error
 * can never trigger Enclave Cloud plan or provisioning copy).
 */
internal abstract class ProvidedProxyInferenceServiceBase(
    protected val tokenPort: ProvidedInferenceTokenPort,
    protected val endpointPort: ProvidedEndpointsPort,
    protected val okHttpClient: OkHttpClient,
    protected val telemetry: Telemetry,
) : RustCompatibleInferenceService {
    protected val sseParser = ProvidedSseParser()

    protected abstract val logTag: String

    protected abstract val unsupportedSendPromptName: String

    protected abstract val endpointNotConfiguredMessage: String

    protected abstract val requestModelId: String

    protected abstract fun turnDebugMessage(): String

    /**
     * Pre-build eligibility validation, invoked after token/endpoint
     * resolution and before any request-body building. No-op by default;
     * BYOK overrides it with its vault-provider check so an ineligible
     * provider surfaces the typed not-configured error before body
     * building can fail on malformed message metadata.
     */
    protected open fun validateProviderEligible() = Unit

    /** Wraps the mapper's inner body into the wire request body. */
    protected abstract fun wrapRequestBody(innerBody: JsonObject): JsonObject

    protected abstract suspend fun mapHttpError(response: Response): ProvidedInferenceException

    override val baseUrl: String? get() = endpointPort.url(PROVIDED_INFERENCE_PROXY_FUNCTION)

    override fun sendPrompt(
        prompt: String,
        closeConversation: Boolean,
    ): Flow<InferenceEvent> =
        error("sendPrompt not supported; $unsupportedSendPromptName is wrapped by RustLoopInferenceService")

    override fun sendPrompt(
        prompt: String,
        options: GenerationOptions,
        closeConversation: Boolean,
    ): Flow<InferenceEvent> =
        error("sendPrompt not supported; $unsupportedSendPromptName is wrapped by RustLoopInferenceService")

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
        // ENC-1294: one proxy-request span per turn; typed failures thrown
        // below are marked on the span by Telemetry.trace with a bounded
        // reason (no exception attached) and rethrown unchanged.
        val span =
            TraceSpan(
                kind = SpanKind.PROXY_REQUEST,
                attributes =
                    listOf(
                        SpanAttribute.Operation(OperationName("proxy.request")),
                        SpanAttribute.Model(TelemetryModelId(requestModelId)),
                    ),
            )
        return telemetry.trace(span) {
            DebugLog.d(logTag, turnDebugMessage())
            try {
                val idToken =
                    tokenPort.idToken()?.takeIf { it.isNotBlank() }
                        ?: throw ProvidedInferenceException.Unauthenticated()
                val endpoint =
                    endpointPort.url(PROVIDED_INFERENCE_PROXY_FUNCTION)?.takeIf { it.isNotBlank() }
                        ?: throw InferenceModelNotConfiguredException(
                            endpointNotConfiguredMessage,
                        )
                validateProviderEligible()
                val innerBody =
                    ProvidedRequestMapper.buildRequestBody(
                        catalogModelId = requestModelId,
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
                val body = wrapRequestBody(innerBody)
                val request =
                    Request
                        .Builder()
                        .url(endpoint)
                        .header("Authorization", "Bearer $idToken")
                        .header("Accept", "text/event-stream")
                        .post(body.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                return@trace streamTurn(request, onTextToken, onThinkingToken)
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
}
