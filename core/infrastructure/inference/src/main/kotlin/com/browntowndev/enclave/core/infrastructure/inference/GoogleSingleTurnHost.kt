package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ToolEnvelopeParserPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ProviderAppendOnlyContext
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Host surface for [GoogleSdkSingleTurn], implemented once by
 * [GoogleInferenceServiceImpl]'s forwarding object. The single-turn
 * collaborator depends only on this contract, never on the service itself
 * (the [OpenAiSingleTurnHost] pattern). The append-only context and the
 * active tool names stay owned by the service; the collaborator reads and
 * writes them through these vars so the turn logic moves verbatim.
 */
internal interface GoogleSingleTurnHost {
    val sdkClient: GoogleGenAiSdkClient
    val modelId: String
    val modelType: ModelType
    val baseUrl: String?
    val loggingPort: LoggingPort
    val toolEnvelopeParserPort: ToolEnvelopeParserPort
    val telemetrySupport: InferenceTelemetrySupport?
    val telemetryEventPort: TelemetryEventPort?
    val decryptBytes: ((ByteArray) -> ByteArray?)?
    val promptCacheSession: GooglePromptCacheSession
    var appendOnlyContext: ProviderAppendOnlyContext?
    var activeToolNames: List<String>
}
