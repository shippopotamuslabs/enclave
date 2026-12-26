package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.repository.NoopProvidedModelRoutingPort
import com.browntowndev.enclave.application.port.repository.ProvidedModelRoutingPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Response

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
 * [ProvidedRequestMapper], SSE parsing/assembly in [ProvidedSseParser],
 * and the shared proxy turn pipeline in [ProvidedProxyInferenceServiceBase]
 * (ENC-942) — this client keeps only its log line, messages, and its
 * status/code-kind HTTP-error mapping.
 */
// ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case; grouping rejected: a holder would hide the injected graph from its provision site.
@Suppress("LongParameterList")
internal class ProvidedInferenceServiceImpl(
    private val catalogModelId: String,
    private val modelType: ModelType,
    tokenPort: ProvidedInferenceTokenPort,
    endpointPort: ProvidedEndpointsPort,
    loggingPort: LoggingPort,
    okHttpClient: OkHttpClient = OkHttpClient(),
    private val providedModelRoutingPort: ProvidedModelRoutingPort = NoopProvidedModelRoutingPort,
) : ProvidedProxyInferenceServiceBase(tokenPort, endpointPort, loggingPort, okHttpClient) {
    override val logTag: String get() = TAG

    override val unsupportedSendPromptName: String get() = "ProvidedInferenceServiceImpl"

    override val endpointNotConfiguredMessage: String get() = "Provided inference endpoint is not configured."

    override val requestModelId: String get() = catalogModelId

    override fun turnDebugMessage(): String = "Provided turn modelType=$modelType model=$catalogModelId"

    override fun wrapRequestBody(innerBody: JsonObject): JsonObject {
        val modelId =
            ProvidedProviderBlockSerializer.modelIdOf(innerBody) ?: catalogModelId
        val configuration =
            providedModelRoutingPort.snapshot.value[modelId]
                ?: OpenRouterRoutingConfiguration()
        return ProvidedProviderBlockSerializer.attach(innerBody, configuration)
    }

    override suspend fun mapHttpError(response: Response): ProvidedInferenceException {
        val info = ProvidedHttpSupport.readErrorInfo(response, loggingPort, TAG)
        loggingPort.warning(TAG, "Provided inference HTTP ${response.code} code=${info.code}")
        return when (info.kind) {
            ProvidedHttpErrorKind.UNAUTHENTICATED -> ProvidedInferenceException.Unauthenticated()
            ProvidedHttpErrorKind.ALLOWANCE_EXHAUSTED -> ProvidedInferenceException.AllowanceExhausted()
            ProvidedHttpErrorKind.KEY_NOT_PROVISIONED -> ProvidedInferenceException.KeyNotProvisioned()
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
