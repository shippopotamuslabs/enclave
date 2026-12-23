package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.util.stringOrNull
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

internal fun redactToolOutcome(outcome: ToolOutcome): ToolOutcome =
    outcome.copy(errorMessage = TelemetryPayloadRedactor.redact(outcome.errorMessage))

internal fun encodeToolOutcome(outcome: ToolOutcome): String =
    buildJsonObject {
        put("eventId", JsonPrimitive(outcome.eventId))
        put("timestampMs", JsonPrimitive(outcome.timestampMs))
        put("toolName", JsonPrimitive(outcome.toolName))
        put("latencyMs", JsonPrimitive(outcome.latencyMs))
        put("success", JsonPrimitive(outcome.success))
        outcome.errorMessage?.let { put("errorMessage", JsonPrimitive(it)) }
        put("severity", JsonPrimitive(outcome.severity.name))
        outcome.provider?.let { put("provider", JsonPrimitive(it)) }
        outcome.modelId?.let { put("modelId", JsonPrimitive(it)) }
        outcome.failureClass?.let { put("failureClass", JsonPrimitive(it.name)) }
        outcome.errorType?.let { put("errorType", JsonPrimitive(it.code)) }
    }.toString()

internal fun decodeToolOutcome(payloadJson: String): ToolOutcome {
    val json = telemetryJson.parseToJsonElement(payloadJson).jsonObject
    return ToolOutcome(
        eventId = json.string("eventId"),
        timestampMs = json.long("timestampMs"),
        toolName = json.string("toolName"),
        latencyMs = json.long("latencyMs"),
        success = json.boolean("success"),
        errorMessage = json.stringOrNull("errorMessage"),
        severity = TelemetrySeverity.valueOf(json.string("severity")),
        provider = json.stringOrNull("provider"),
        modelId = json.stringOrNull("modelId"),
        failureClass =
            json.stringOrNull("failureClass")?.let {
                runCatching { FailureClassification.valueOf(it) }.getOrNull()
            },
        errorType = json.stringOrNull("errorType")?.let { OperationErrorType.fromCode(it) },
    )
}
