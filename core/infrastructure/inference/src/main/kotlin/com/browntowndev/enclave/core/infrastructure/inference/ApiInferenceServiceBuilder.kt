package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.inference.ToolEnvelopeParserPort
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.sha256Hex

/**
 * API (BYOK cloud) service construction for [InferenceFactoryImpl]:
 * uncached SDK service builds, API service identity, and request-header
 * construction. Extracted verbatim from InferenceFactoryImpl (ENC-795); the
 * active-service cache and its lock stay with the factory's
 * [ActiveServiceCache], and Rust-loop wrapping lives in
 * [RustLoopWrapperFactory].
 */
internal class ApiInferenceServiceBuilder(
    private val openAiClientProvider: OpenAiClientProviderPort,
    private val anthropicClientProvider: AnthropicClientProviderPort,
    private val googleGenAiClientProvider: GoogleGenAiClientProviderPort,
    private val loggingPort: LoggingPort,
    private val toolEnvelopeParserPort: ToolEnvelopeParserPort,
    private val toolStreamGatePort: ToolStreamGatePort,
    private val telemetrySupport: InferenceTelemetrySupport,
    private val telemetryEventPort: TelemetryEventPort,
    private val openRouterAppInfo: OpenRouterAppInfo,
    private val decryptBytesProvider: () -> ((ByteArray) -> ByteArray?)?,
) {
    private companion object {
        const val GEMINI_API_VERSION = "v1alpha"
        const val HTTP_HEADER_ASCII_MIN = 32
        const val HTTP_HEADER_ASCII_MAX = 126
        const val OPENROUTER_TITLE_MAX_LENGTH = 128
    }

    fun buildUncachedApiService(
        apiConfig: ApiModelConfiguration,
        apiCreds: ApiCredentials,
        apiKey: String,
        requestHeaders: Map<String, String>,
        resolvedBaseUrl: String?,
        modelType: ModelType,
    ): LlmInferencePort =
        ApiInferenceServiceFactory.buildUncachedService(
            apiConfig = apiConfig,
            apiCreds = apiCreds,
            apiKey = apiKey,
            requestHeaders = requestHeaders,
            resolvedBaseUrl = resolvedBaseUrl,
            modelType = modelType,
            openAiClientProvider = openAiClientProvider,
            anthropicClientProvider = anthropicClientProvider,
            googleGenAiClientProvider = googleGenAiClientProvider,
            loggingPort = loggingPort,
            toolEnvelopeParserPort = toolEnvelopeParserPort,
            toolStreamGatePort = toolStreamGatePort,
            telemetrySupport = telemetrySupport,
            telemetryEventPort = telemetryEventPort,
            decryptBytes = decryptBytesProvider(),
        )

    internal fun createApiIdentity(
        modelType: ModelType,
        apiConfig: ApiModelConfiguration,
        apiCredentials: ApiCredentials,
        apiKey: String,
        requestHeaders: Map<String, String>,
        resolvedBaseUrl: String?,
    ): ServiceIdentity.Api =
        ServiceIdentity.Api(
            modelType = modelType,
            configId = apiConfig.id,
            credentialsId = apiCredentials.id,
            provider = apiCredentials.provider,
            modelId = apiConfig.modelId,
            baseUrl = resolvedBaseUrl,
            reasoningEffort = apiConfig.reasoningEffort?.wireValue,
            openRouterRouting =
                OpenRouterRoutingIdentity(
                    providerSort = apiConfig.openRouterRouting.providerSort.wireValue,
                    allowFallbacks = apiConfig.openRouterRouting.allowFallbacks,
                    requireParameters = apiConfig.openRouterRouting.requireParameters,
                    dataCollectionPolicy = apiConfig.openRouterRouting.dataCollectionPolicy.wireValue,
                    zeroDataRetention = apiConfig.openRouterRouting.zeroDataRetention,
                    preferredProvider = apiConfig.openRouterRouting.preferredProvider,
                ),
            googleApiVersion =
                if (apiCredentials.provider == ApiProvider.GOOGLE) {
                    GEMINI_API_VERSION
                } else {
                    null
                },
            headersHash =
                requestHeaders.entries
                    .sortedBy { it.key.lowercase() }
                    .joinToString(separator = ",") { (key, value) -> "$key=$value" }
                    .sha256Hex(),
            apiKeyHash = apiKey.sha256Hex(),
        )

    fun buildRequestHeaders(
        provider: ApiProvider,
        customHeaders: Map<String, String>,
    ): Map<String, String> {
        val normalizedCustomHeaders =
            customHeaders
                .filterValues { it.isNotBlank() }
        if (provider != ApiProvider.OPENROUTER) {
            return normalizedCustomHeaders
        }

        val openRouterDefaults =
            mapOf(
                "HTTP-Referer" to "android-app://${openRouterAppInfo.packageName}",
                "X-OpenRouter-Title" to openRouterAppTitle(),
            )
        return openRouterDefaults + normalizedCustomHeaders
    }

    fun openRouterAppTitle(): String {
        val ascii =
            openRouterAppInfo.label
                .map { character ->
                    if (character.code in HTTP_HEADER_ASCII_MIN..HTTP_HEADER_ASCII_MAX) character else '?'
                }.joinToString("")
                .trim()
                .take(OPENROUTER_TITLE_MAX_LENGTH)
        return ascii.ifBlank { "Enclave" }
    }
}
