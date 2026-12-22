package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.openai.client.OpenAIClient

class ApiInferenceServiceImpl(
    client: OpenAIClient,
    modelId: String,
    provider: String,
    modelType: ModelType,
    baseUrl: String? = null,
    loggingPort: LoggingPort,
    toolStreamGatePort: ToolStreamGatePort,
    telemetrySupport: InferenceTelemetrySupport? = null,
    telemetryEventPort: TelemetryEventPort? = null,
    decryptBytes: ((ByteArray) -> ByteArray?)? = null,
    promptCacheDiagnostics: PromptCacheDiagnosticsPort? = null,
) : BaseOpenAiSdkInferenceService(
        client = client,
        modelId = modelId,
        provider = provider,
        modelType = modelType,
        baseUrl = baseUrl,
        loggingPort = loggingPort,
        toolStreamGatePort = toolStreamGatePort,
        telemetrySupport = telemetrySupport,
        telemetryEventPort = telemetryEventPort,
        decryptBytes = decryptBytes,
        promptCacheDiagnostics = promptCacheDiagnostics,
    ) {
    override val tag: String = "ApiInferenceService"
}
