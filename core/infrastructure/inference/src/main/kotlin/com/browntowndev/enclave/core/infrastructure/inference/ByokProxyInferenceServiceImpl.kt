package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.sanitizeTelemetryProvider
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.config.byokVaultProviderId
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Response

/**
 * BYOK-through-proxy inference client (ENC-1159, ENC-1161): for a
 * vaulted credential on an OpenAI-compatible provider, POSTs the Chat
 * Completions turn to the Enclave `inferenceProxy` function (BYOK
 * branch, selected server-side by the envelope's credentialId) — the
 * device never holds the provider key. Request
 * building and SSE parsing reuse the Provided client's mapper/parser;
 * the proxy forwards the inner body to the provider's canonical base
 * URL with the vaulted key and streams SSE back byte-identical.
 * Implements [RustCompatibleInferenceService] so the factory wraps it
 * in the Rust loop exactly like the direct BYOK services.
 *
 * Error mapping: shared proxy gate codes (`unauthenticated` /
 * `entitlement_required` / `rate_limited`) map to the typed Provided
 * exceptions via [mapProxyErrorByCode] with `includeProvidedOnlyCodes = false`;
 * all other codes (including `byok_*` and any Provided-only billing/key codes)
 * stay in [ProvidedInferenceException.Upstream] so BYOK never triggers
 * Enclave Cloud plan or provisioning copy.
 *
 * The shared proxy turn pipeline lives in
 * [ProvidedProxyInferenceServiceBase] (ENC-942); this client keeps only
 * its envelope, log line, messages, and its code-only HTTP-error mapping.
 */
// ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class ByokProxyInferenceServiceImpl(
    private val vaultCredentialId: String,
    private val provider: ApiProvider,
    private val modelId: String,
    private val modelType: ModelType,
    tokenPort: ProvidedInferenceTokenPort,
    endpointPort: ProvidedEndpointsPort,
    telemetry: Telemetry,
    okHttpClient: OkHttpClient = OkHttpClient(),
    private val providerBaseUrl: String? = null,
) : ProvidedProxyInferenceServiceBase(tokenPort, endpointPort, okHttpClient, telemetry) {
    override val logTag: String get() = TAG

    override val unsupportedSendPromptName: String get() = "ByokProxyInferenceServiceImpl"

    override val endpointNotConfiguredMessage: String get() = "BYOK proxy endpoint is not configured."

    override val requestModelId: String get() = modelId

    override val resolvedModelId: String? get() = modelId

    override val telemetryProvider: String?
        get() =
            sanitizeTelemetryProvider(
                rawUrl = providerBaseUrl ?: provider.defaultBaseUrl() ?: defaultProxyProviderBaseUrl(provider),
                fallback = provider.name.lowercase(),
            )

    override fun turnDebugMessage(): String =
        "BYOK proxy turn modelType=$modelType provider=$provider model=$modelId"

    /**
     * Eligibility runs before body building (HEAD order, ENC-942 fix
     * round 3): an ineligible provider must surface the typed
     * not-configured error even when message metadata would make
     * `buildRequestBody` throw a raw `IllegalStateException`.
     */
    override fun validateProviderEligible() {
        vaultProviderId()
    }

    private fun vaultProviderId(): String =
        provider.byokVaultProviderId
            ?: throw InferenceModelNotConfiguredException(
                "${provider.displayName} credentials cannot use the BYOK proxy.",
            )

    override fun wrapRequestBody(innerBody: JsonObject): JsonObject =
        buildJsonObject {
            put("credentialId", vaultCredentialId)
            // validateProviderEligible() has already thrown for an
            // ineligible provider before body building, so this cannot throw here.
            put("provider", vaultProviderId())
            put("path", CHAT_COMPLETIONS_PATH)
            put("body", innerBody)
        }

    override suspend fun mapHttpError(response: Response): ProvidedInferenceException {
        val info = ProvidedHttpSupport.readErrorInfo(response, TAG)
        DebugLog.w(TAG, "BYOK proxy HTTP ${response.code} code=${info.code}")
        return mapProxyErrorByCode(
            status = response.code,
            code = info.code,
            fallbackCode = "byok_upstream_error",
            includeProvidedOnlyCodes = false,
            retryAfterMs = info.retryAfterMs,
        ).also { if (info.message.isNotBlank()) DebugLog.d(TAG, "BYOK proxy error: ${info.message}") }
    }

    private companion object {
        const val TAG = "ByokProxyInference"
        const val CHAT_COMPLETIONS_PATH = "/chat/completions"

        fun defaultProxyProviderBaseUrl(provider: ApiProvider): String? =
            when (provider) {
                ApiProvider.OPENAI -> "https://api.openai.com/v1"
                ApiProvider.ANTHROPIC -> "https://api.anthropic.com/v1"
                ApiProvider.OPENROUTER -> "https://openrouter.ai/api/v1"
                else -> null
            }
    }
}
