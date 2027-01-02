package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.INFERENCE_GATEWAY_FUNCTION
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.repository.NoopProvidedModelRoutingPort
import com.browntowndev.enclave.application.port.repository.ProvidedModelRoutingPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.sanitizeTelemetryProvider
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.config.supportsByokVaultProxyChat
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.SpanAttribute
import com.browntowndev.enclave.domain.model.telemetry.SpanKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryModelId
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

internal sealed interface GatewayIdentity {
    data object Provided : GatewayIdentity

    data class Vaulted(
        val credentialId: String,
        val provider: ApiProvider,
        val providerBaseUrl: String? = null,
        val openRouterRouting: OpenRouterRoutingConfiguration? = null,
    ) : GatewayIdentity
}

// ENC-1434 (LongParameterList): gateway identity plus the shared Provided ports.
@Suppress("LongParameterList")
internal class GatewayInferenceServiceImpl(
    private val identity: GatewayIdentity,
    private val modelId: String,
    private val modelType: ModelType,
    private val decryptImageBytes: ((ByteArray) -> ByteArray?)? = null,
    private val providedModelRoutingPort: ProvidedModelRoutingPort = NoopProvidedModelRoutingPort,
    private val tokenPort: ProvidedInferenceTokenPort,
    private val endpointPort: ProvidedEndpointsPort,
    private val telemetry: Telemetry,
    private val okHttpClient: OkHttpClient = OkHttpClient(),
) : RustCompatibleInferenceService {
    private val sseParser = GatewaySseParser()

    private val vault: GatewayIdentity.Vaulted? = identity as? GatewayIdentity.Vaulted

    // Kept as a derived field: factory identity/reflection seams read it.
    private val vaultCredentialId: String? = vault?.credentialId

    private val provider: ApiProvider? get() = vault?.provider

    private val isProvided: Boolean get() = identity is GatewayIdentity.Provided

    private val logTag: String get() = if (isProvided) TAG_PROVIDED else TAG_BYOK

    private val endpointNotConfiguredMessage: String
        get() =
            if (isProvided) {
                "Provided inference endpoint is not configured."
            } else {
                "BYOK proxy endpoint is not configured."
            }

    override val baseUrl: String? get() = endpointPort.url(INFERENCE_GATEWAY_FUNCTION)

    override val resolvedModelId: String? get() = modelId

    override val telemetryProvider: String?
        get() {
            val currentVault = vault ?: return sanitizeTelemetryProvider(baseUrl, fallback = "provided")
            val currentProvider = currentVault.provider
            return sanitizeTelemetryProvider(
                rawUrl =
                    currentVault.providerBaseUrl ?: currentProvider.defaultBaseUrl()
                        ?: defaultProxyProviderBaseUrl(currentProvider),
                fallback = currentProvider.name.lowercase(),
            )
        }

    override fun sendPrompt(
        prompt: String,
        closeConversation: Boolean,
    ): Flow<InferenceEvent> = error("sendPrompt not supported; GatewayInferenceServiceImpl is wrapped by RustLoopInferenceService")

    override fun sendPrompt(
        prompt: String,
        options: GenerationOptions,
        closeConversation: Boolean,
    ): Flow<InferenceEvent> = error("sendPrompt not supported; GatewayInferenceServiceImpl is wrapped by RustLoopInferenceService")

    override suspend fun setHistory(messages: List<ChatMessage>) = Unit

    override suspend fun closeSession() = Unit

    @Suppress("LongParameterList")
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
        val span =
            TraceSpan(
                kind = SpanKind.PROXY_REQUEST,
                attributes =
                    listOf(
                        SpanAttribute.Operation(OperationName("proxy.request")),
                        SpanAttribute.Model(TelemetryModelId(modelId)),
                    ),
            )
        return telemetry.trace(span) {
            DebugLog.d(logTag, turnDebugMessage())
            try {
                val idToken =
                    tokenPort.idToken()?.takeIf { it.isNotBlank() }
                        ?: throw ProvidedInferenceException.Unauthenticated()
                val endpoint =
                    endpointPort.url(INFERENCE_GATEWAY_FUNCTION)?.takeIf { it.isNotBlank() }
                        ?: throw InferenceModelNotConfiguredException(endpointNotConfiguredMessage)
                validateProviderEligible()
                val resolvedImageParts = resolveGatewayStagedImageParts(options.imageUris, decryptImageBytes, logTag)
                val requestBody =
                    GatewayRequestMapper
                        .buildRequest(
                            modelId = modelId,
                            credentialId = vaultCredentialId,
                            provider = provider,
                            sessionMessages = sessionMessages,
                            systemPrompt = systemPrompt,
                            contextSidecars = contextSidecars,
                            availableTools = availableTools,
                            allowToolCall = allowToolCall,
                            options = options,
                            openRouterRouting = turnRoutingConfiguration(),
                            resolvedImageParts = resolvedImageParts,
                        ).toJson()
                val request =
                    Request
                        .Builder()
                        .url(endpoint)
                        .header("Authorization", "Bearer $idToken")
                        .header("Accept", "text/event-stream")
                        .post(requestBody.toString().toRequestBody("application/json".toMediaType()))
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

    private fun turnDebugMessage(): String =
        if (isProvided) {
            "Provided turn modelType=$modelType model=$modelId"
        } else {
            "BYOK proxy turn modelType=$modelType provider=$provider model=$modelId"
        }

    private fun validateProviderEligible() {
        if (isProvided) return
        val currentProvider = provider
        if (currentProvider == null || !currentProvider.supportsByokVaultProxyChat) {
            throw InferenceModelNotConfiguredException(
                "${currentProvider?.displayName ?: "BYOK"} credentials cannot use the BYOK proxy.",
            )
        }
    }

    private fun turnRoutingConfiguration(): OpenRouterRoutingConfiguration? =
        if (isProvided) {
            providedModelRoutingPort.snapshot.value[modelId] ?: OpenRouterRoutingConfiguration()
        } else {
            vault?.openRouterRouting
        }

    private suspend fun streamTurn(
        request: Request,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
    ): AgentModelTurnResult {
        val response = ProvidedHttpSupport.executeCall(okHttpClient.newCall(request))
        return response.use { resp ->
            if (!resp.isSuccessful) throw mapHttpError(resp)
            sseParser.consumeSse(
                response = resp,
                onTextToken = onTextToken,
                onThinkingToken = onThinkingToken,
                includeProvidedOnlyCodes = isProvided,
            )
        }
    }

    private suspend fun mapHttpError(response: Response): ProvidedInferenceException {
        val info = ProvidedHttpSupport.readErrorInfo(response, logTag)
        DebugLog.w(logTag, "Gateway inference HTTP ${response.code} code=${info.code}")
        return mapProxyErrorByCode(
            status = response.code,
            code = info.code,
            fallbackCode = if (isProvided) "provided_upstream_error" else "byok_upstream_error",
            includeProvidedOnlyCodes = isProvided,
            retryAfterMs = info.retryAfterMs,
        ).also { if (info.message.isNotBlank()) DebugLog.d(logTag, "Gateway inference error: ${info.message}") }
    }

    private companion object {
        const val TAG_PROVIDED = "ProvidedInference"
        const val TAG_BYOK = "ByokProxyInference"

        fun defaultProxyProviderBaseUrl(provider: ApiProvider): String? =
            when (provider) {
                ApiProvider.OPENAI -> "https://api.openai.com/v1"
                ApiProvider.ANTHROPIC -> "https://api.anthropic.com/v1"
                else -> null
            }
    }
}

internal suspend fun resolveGatewayStagedImageParts(
    imageUris: List<String>,
    decryptImageBytes: ((ByteArray) -> ByteArray?)?,
    logTag: String,
): Map<String, EnclaveImagePartDto> {
    val stagedUris = imageUris.filter { GatewayRequestMapper.imagePartForUri(it) == null }
    if (stagedUris.isEmpty()) return emptyMap()
    val resolved = mutableMapOf<String, EnclaveImagePartDto>()
    for (uri in stagedUris) {
        val payload =
            try {
                withContext(Dispatchers.IO) { fromUri(uri, decryptImageBytes) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w(logTag, "Gateway image resolution failed scheme=${uri.substringBefore(':')} error=${e.message}")
                throw ProvidedInferenceException.Upstream(0, "gateway_image_unresolved")
            }
        resolved[uri] = EnclaveImagePartDto(data = payload.base64, mimeType = payload.mimeType)
    }
    return resolved
}

