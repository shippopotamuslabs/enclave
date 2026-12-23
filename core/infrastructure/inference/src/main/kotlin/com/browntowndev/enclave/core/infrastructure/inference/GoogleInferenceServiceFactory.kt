package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.inference.ToolEnvelopeParserPort
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Google (BYOK cloud) service construction for [InferenceFactoryImpl]
 * (ENC-917): owns building the raw Gemini service (GenAI SDK client adapter
 * plus service) and its Rust-loop wrapping. Extracted verbatim from the
 * former provider dispatch in `ApiInferenceServiceFactory`;
 * [ApiInferenceServiceBuilder] delegates here for [ApiProvider.GOOGLE]
 * credentials only.
 */
internal class GoogleInferenceServiceFactory(
    private val googleGenAiClientProvider: GoogleGenAiClientProviderPort,
    private val loggingPort: LoggingPort,
    private val toolEnvelopeParserPort: ToolEnvelopeParserPort,
    private val toolStreamGatePort: ToolStreamGatePort,
    private val telemetrySupport: InferenceTelemetrySupport,
    private val telemetryEventPort: TelemetryEventPort,
    private val decryptBytesProvider: () -> ((ByteArray) -> ByteArray?)?,
    private val rustLoopWrapperFactory: RustLoopWrapperFactory,
) {
    fun buildUncachedService(
        apiConfig: ApiModelConfiguration,
        apiKey: String,
        requestHeaders: Map<String, String>,
        resolvedBaseUrl: String?,
        modelType: ModelType,
    ): LlmInferencePort {
        val client =
            googleGenAiClientProvider.getClient(
                apiKey = apiKey,
                baseUrl = resolvedBaseUrl,
                headers = requestHeaders,
            )
        val sdkClient =
            GoogleGenAiSdkClientImpl(
                clientProvider = { client },
                modelType = modelType,
                loggingPort = loggingPort,
            )
        return GoogleInferenceServiceImpl(
            sdkClient = sdkClient,
            modelId = apiConfig.modelId,
            modelType = modelType,
            baseUrl = resolvedBaseUrl,
            loggingPort = loggingPort,
            toolEnvelopeParserPort = toolEnvelopeParserPort,
            toolStreamGatePort = toolStreamGatePort,
            telemetrySupport = telemetrySupport,
            telemetryEventPort = telemetryEventPort,
            decryptBytes = decryptBytesProvider(),
        )
    }

    fun buildWrappedService(
        apiConfig: ApiModelConfiguration,
        apiKey: String,
        requestHeaders: Map<String, String>,
        resolvedBaseUrl: String?,
        modelType: ModelType,
    ): LlmInferencePort =
        rustLoopWrapperFactory.wrapWithRustLoop(
            service =
                buildUncachedService(
                    apiConfig = apiConfig,
                    apiKey = apiKey,
                    requestHeaders = requestHeaders,
                    resolvedBaseUrl = resolvedBaseUrl,
                    modelType = modelType,
                ),
            provider = ApiProvider.GOOGLE.name,
            modelType = modelType,
        )
}
