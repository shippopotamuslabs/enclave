package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.BYOK_PROXY_FUNCTION
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.config.byokVaultProviderId
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * BYOK-through-proxy inference client (ENC-1159): for a vaulted
 * credential on an OpenAI-compatible provider, POSTs the Chat
 * Completions turn to the Enclave `byokProxy` function with the vault
 * credential id — the device never holds the provider key. Request
 * building and SSE parsing reuse the Provided client's mapper/parser;
 * the proxy forwards the inner body to the provider's canonical base
 * URL with the vaulted key and streams SSE back byte-identical.
 * Implements [RustCompatibleInferenceService] so the factory wraps it
 * in the Rust loop exactly like the direct BYOK services.
 *
 * Error mapping: proxy gate vocabulary (`unauthenticated` /
 * `entitlement_required` / `rate_limited`) maps to the typed Provided
 * exceptions; a passed-through upstream status keeps its own code in
 * [ProvidedInferenceException.Upstream] so a rejected provider key is
 * not mistaken for a signed-out session.
 */
class ByokProxyInferenceServiceImpl(
    private val vaultCredentialId: String,
    private val provider: ApiProvider,
    private val modelId: String,
    private val modelType: ModelType,
    private val tokenPort: ProvidedInferenceTokenPort,
    private val endpointPort: ProvidedEndpointsPort,
    private val loggingPort: LoggingPort,
    private val okHttpClient: OkHttpClient = OkHttpClient(),
) : RustCompatibleInferenceService {
    private val sseParser = ProvidedSseParser(loggingPort)

    override val baseUrl: String? get() = endpointPort.url(BYOK_PROXY_FUNCTION)

    override fun sendPrompt(
        prompt: String,
        closeConversation: Boolean,
    ): Flow<InferenceEvent> =
        error("sendPrompt not supported; ByokProxyInferenceServiceImpl is wrapped by RustLoopInferenceService")

    override fun sendPrompt(
        prompt: String,
        options: GenerationOptions,
        closeConversation: Boolean,
    ): Flow<InferenceEvent> =
        error("sendPrompt not supported; ByokProxyInferenceServiceImpl is wrapped by RustLoopInferenceService")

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
        loggingPort.debug(TAG, "BYOK proxy turn modelType=$modelType provider=$provider model=$modelId")
        try {
            val idToken =
                tokenPort.idToken()?.takeIf { it.isNotBlank() }
                    ?: throw ProvidedInferenceException.Unauthenticated()
            val endpoint =
                endpointPort.url(BYOK_PROXY_FUNCTION)?.takeIf { it.isNotBlank() }
                    ?: throw InferenceModelNotConfiguredException(
                        "BYOK proxy endpoint is not configured.",
                    )
            val providerId =
                provider.byokVaultProviderId
                    ?: throw InferenceModelNotConfiguredException(
                        "${provider.displayName} credentials cannot use the BYOK proxy.",
                    )
            val innerBody =
                ProvidedRequestMapper.buildRequestBody(
                    catalogModelId = modelId,
                    sessionMessages = sessionMessages,
                    systemPrompt = systemPrompt,
                    contextSidecars = contextSidecars,
                    availableTools = availableTools,
                    allowToolCall = allowToolCall,
                    options = options,
                )
            val body =
                buildJsonObject {
                    put("credentialId", vaultCredentialId)
                    put("provider", providerId)
                    put("path", CHAT_COMPLETIONS_PATH)
                    put("body", innerBody)
                }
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
        loggingPort.warning(TAG, "BYOK proxy HTTP ${response.code} code=${info.code}")
        return when {
            info.code == "unauthenticated" -> ProvidedInferenceException.Unauthenticated()
            info.code == "entitlement_required" ->
                ProvidedInferenceException.EntitlementRequired(info.code)
            info.code == "rate_limited" -> ProvidedInferenceException.RateLimited()
            else -> ProvidedInferenceException.Upstream(response.code, info.code.ifBlank { "upstream_error" })
        }.also { if (info.message.isNotBlank()) loggingPort.debug(TAG, "BYOK proxy error: ${info.message}") }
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
        const val TAG = "ByokProxyInference"
        const val CHAT_COMPLETIONS_PATH = "/chat/completions"
    }
}
