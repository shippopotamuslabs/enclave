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

/**
 * OpenAI-style (BYOK cloud) service construction for [InferenceFactoryImpl]
 * (ENC-917): owns building the raw OpenAI-SDK services (DeepSeek, Z.ai,
 * OpenRouter, xAI, and the generic OpenAI-compatible service) and their
 * Rust-loop wrapping. Extracted verbatim from the former provider dispatch
 * in `ApiInferenceServiceFactory`; [ApiInferenceServiceBuilder] delegates
 * here for every provider other than Anthropic and Google, including the
 * media-only FAL rejection.
 */
internal class OpenAiCompatibleInferenceServiceFactory(
    private val openAiClientProvider: OpenAiClientProviderPort,
    private val loggingPort: LoggingPort,
    private val toolStreamGatePort: ToolStreamGatePort,
    private val telemetrySupport: InferenceTelemetrySupport,
    private val telemetryEventPort: TelemetryEventPort,
    private val decryptBytesProvider: () -> ((ByteArray) -> ByteArray?)?,
    private val rustLoopWrapperFactory: RustLoopWrapperFactory,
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
                        openAiClientProvider.getClient(
                            apiKey = apiKey,
                            baseUrl = resolvedBaseUrl,
                            headers = requestHeaders,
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
                        openAiClientProvider.getClient(
                            apiKey = apiKey,
                            baseUrl = resolvedBaseUrl,
                            headers = requestHeaders,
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
                        openAiClientProvider.getClient(
                            apiKey = apiKey,
                            baseUrl = resolvedBaseUrl,
                            headers = requestHeaders,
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
                        openAiClientProvider.getClient(
                            apiKey = apiKey,
                            baseUrl = resolvedBaseUrl,
                            headers = requestHeaders,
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
                        openAiClientProvider.getClient(
                            apiKey = apiKey,
                            baseUrl = resolvedBaseUrl,
                            headers = requestHeaders,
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

    fun buildWrappedService(
        apiConfig: ApiModelConfiguration,
        apiCreds: ApiCredentials,
        apiKey: String,
        requestHeaders: Map<String, String>,
        resolvedBaseUrl: String?,
        modelType: ModelType,
    ): LlmInferencePort =
        rustLoopWrapperFactory.wrapWithRustLoop(
            service =
                buildUncachedService(
                    apiConfig = apiConfig,
                    apiCreds = apiCreds,
                    apiKey = apiKey,
                    requestHeaders = requestHeaders,
                    resolvedBaseUrl = resolvedBaseUrl,
                    modelType = modelType,
                ),
            provider = apiCreds.provider.name,
            modelType = modelType,
        )
}
