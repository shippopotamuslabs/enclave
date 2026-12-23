package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.openai.client.OpenAIClient

/**
 * OpenAI-style (BYOK cloud) service construction for [InferenceFactoryImpl]
 * (ENC-917): owns building the raw OpenAI-SDK services (DeepSeek, Z.ai,
 * OpenRouter, xAI, and the generic OpenAI-compatible service). Extracted
 * verbatim from the former provider dispatch in `ApiInferenceServiceFactory`;
 * [ApiInferenceServiceBuilder] delegates here for every provider other than
 * Anthropic and Google, including the media-only FAL rejection, and applies
 * the Rust-loop wrap itself.
 */
internal class OpenAiCompatibleInferenceServiceFactory(
    private val openAiClientProvider: OpenAiClientProviderPort,
    private val loggingPort: LoggingPort,
    private val toolStreamGatePort: ToolStreamGatePort,
    private val telemetrySupport: InferenceTelemetrySupport,
    private val telemetryEventPort: TelemetryEventPort,
    private val decryptBytesProvider: () -> ((ByteArray) -> ByteArray?)?,
) {
    fun buildUncachedService(
        apiConfig: ApiModelConfiguration,
        apiCreds: ApiCredentials,
        apiKey: String,
        requestHeaders: Map<String, String>,
        resolvedBaseUrl: String?,
        modelType: ModelType,
    ): LlmInferencePort =
        when (apiCreds.provider) {
            ApiProvider.DEEPSEEK ->
                DeepSeekInferenceServiceImpl(
                    client =
                        openAiClient(
                            apiKey = apiKey,
                            resolvedBaseUrl = resolvedBaseUrl,
                            requestHeaders = requestHeaders,
                        ),
                    modelId = apiConfig.modelId,
                    modelType = modelType,
                    baseUrl = resolvedBaseUrl,
                    loggingPort = loggingPort,
                    toolStreamGatePort = toolStreamGatePort,
                    telemetrySupport = telemetrySupport,
                    telemetryEventPort = telemetryEventPort,
                    decryptBytes = decryptBytesProvider(),
                )
            ApiProvider.ZAI ->
                ZaiInferenceServiceImpl(
                    client =
                        openAiClient(
                            apiKey = apiKey,
                            resolvedBaseUrl = resolvedBaseUrl,
                            requestHeaders = requestHeaders,
                        ),
                    modelId = apiConfig.modelId,
                    modelType = modelType,
                    baseUrl = resolvedBaseUrl,
                    loggingPort = loggingPort,
                    toolStreamGatePort = toolStreamGatePort,
                    telemetrySupport = telemetrySupport,
                    telemetryEventPort = telemetryEventPort,
                    decryptBytes = decryptBytesProvider(),
                )
            ApiProvider.OPENROUTER ->
                OpenRouterInferenceServiceImpl(
                    client =
                        openAiClient(
                            apiKey = apiKey,
                            resolvedBaseUrl = resolvedBaseUrl,
                            requestHeaders = requestHeaders,
                        ),
                    modelId = apiConfig.modelId,
                    modelType = modelType,
                    openRouterRouting = apiConfig.openRouterRouting,
                    baseUrl = resolvedBaseUrl,
                    loggingPort = loggingPort,
                    toolStreamGatePort = toolStreamGatePort,
                    telemetrySupport = telemetrySupport,
                    telemetryEventPort = telemetryEventPort,
                    decryptBytes = decryptBytesProvider(),
                )
            ApiProvider.XAI ->
                XaiInferenceServiceImpl(
                    client =
                        openAiClient(
                            apiKey = apiKey,
                            resolvedBaseUrl = resolvedBaseUrl,
                            requestHeaders = requestHeaders,
                        ),
                    modelId = apiConfig.modelId,
                    modelType = modelType,
                    baseUrl = resolvedBaseUrl,
                    loggingPort = loggingPort,
                    toolStreamGatePort = toolStreamGatePort,
                    telemetrySupport = telemetrySupport,
                    telemetryEventPort = telemetryEventPort,
                    decryptBytes = decryptBytesProvider(),
                )
            ApiProvider.FAL ->
                throw IllegalStateException("fal.ai is media-only and cannot be used for chat inference.")
            else ->
                ApiInferenceServiceImpl(
                    client =
                        openAiClient(
                            apiKey = apiKey,
                            resolvedBaseUrl = resolvedBaseUrl,
                            requestHeaders = requestHeaders,
                        ),
                    modelId = apiConfig.modelId,
                    provider = apiCreds.provider.name,
                    modelType = modelType,
                    baseUrl = resolvedBaseUrl,
                    loggingPort = loggingPort,
                    toolStreamGatePort = toolStreamGatePort,
                    telemetrySupport = telemetrySupport,
                    telemetryEventPort = telemetryEventPort,
                    decryptBytes = decryptBytesProvider(),
                )
        }

    private fun openAiClient(
        apiKey: String,
        resolvedBaseUrl: String?,
        requestHeaders: Map<String, String>,
    ): OpenAIClient =
        openAiClientProvider.getClient(
            apiKey = apiKey,
            baseUrl = resolvedBaseUrl,
            headers = requestHeaders,
        )
}
