package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.util.stringOrNull
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryModelId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryProviderName
import com.browntowndev.enclave.domain.model.telemetry.TelemetryToolName
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

internal fun redactToolOutcome(outcome: ToolOutcome): ToolOutcome =
    outcome.copy(
        toolName = TelemetryToolName(TelemetryPayloadRedactor.redact(outcome.toolName.value).orEmpty()),
        provider = TelemetryPayloadRedactor.redact(outcome.provider?.value)?.let(::TelemetryProviderName),
        modelId = TelemetryPayloadRedactor.redact(outcome.modelId?.value)?.let(::TelemetryModelId),
    )

internal fun encodeToolOutcome(outcome: ToolOutcome): String =
    buildJsonObject {
        put("eventId", JsonPrimitive(outcome.eventId.value))
        put("timestampMs", JsonPrimitive(outcome.timestampMs))
        put("toolName", JsonPrimitive(outcome.toolName.value))
        put("latencyMs", JsonPrimitive(outcome.latencyMs))
        put("success", JsonPrimitive(outcome.success))
        put("severity", JsonPrimitive(outcome.severity.name))
        outcome.provider?.let { put("provider", JsonPrimitive(it.value)) }
        outcome.modelId?.let { put("modelId", JsonPrimitive(it.value)) }
        outcome.errorType?.let { put("errorType", JsonPrimitive(it.code)) }
    }.toString()

internal fun decodeToolOutcome(payloadJson: String): ToolOutcome {
    val json = telemetryJson.parseToJsonElement(payloadJson).jsonObject
    // Legacy "failureClass", "errorMessage", and "severity" JSON keys (pre-ENC-1283) are derived/ignored on decode.
    return ToolOutcome(
        eventId = TelemetryEventId(json.string("eventId")),
        timestampMs = json.long("timestampMs"),
        toolName = TelemetryToolName(json.string("toolName")),
        latencyMs = json.long("latencyMs"),
        success = json.boolean("success"),
        provider = json.stringOrNull("provider")?.let(::TelemetryProviderName),
        modelId = json.stringOrNull("modelId")?.let(::TelemetryModelId),
        errorType = json.stringOrNull("errorType")?.let { OperationErrorType.fromCode(it) },
    )
}
