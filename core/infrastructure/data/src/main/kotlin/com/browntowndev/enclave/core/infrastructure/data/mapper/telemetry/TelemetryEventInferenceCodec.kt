package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.util.stringOrNull
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryModelId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryProviderName
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import java.math.BigDecimal

internal fun encodeInferenceOutcome(outcome: InferenceOutcome): String =
    buildJsonObject {
        put("eventId", JsonPrimitive(outcome.eventId.value))
        put("timestampMs", JsonPrimitive(outcome.timestampMs))
        put("provider", JsonPrimitive(outcome.provider.value))
        put("modelId", JsonPrimitive(outcome.modelId.value))
        put("latencyMs", JsonPrimitive(outcome.latencyMs))
        outcome.tokenCount?.let { put("tokenCount", JsonPrimitive(it)) }
        outcome.costUsd?.let { put("costUsd", JsonPrimitive(it.toPlainString())) }
        put("success", JsonPrimitive(outcome.success))
        put("severity", JsonPrimitive(outcome.severity.name))
        outcome.errorType?.let { put("errorType", JsonPrimitive(it.code)) }
    }.toString()

internal fun decodeInferenceOutcome(payloadJson: String): InferenceOutcome {
    val json = telemetryJson.parseToJsonElement(payloadJson).jsonObject
    // Legacy "failureClass" and "errorMessage" JSON keys (pre-ENC-1283) are intentionally ignored on decode.
    return InferenceOutcome(
        eventId = TelemetryEventId(json.string("eventId")),
        timestampMs = json.long("timestampMs"),
        provider = TelemetryProviderName(json.string("provider")),
        modelId = TelemetryModelId(json.string("modelId")),
        latencyMs = json.long("latencyMs"),
        tokenCount = json.intOrNull("tokenCount"),
        costUsd = json.stringOrNull("costUsd")?.let { BigDecimal(it) },
        success = json.boolean("success"),
        severity = TelemetrySeverity.valueOf(json.string("severity")),
        errorType = json.stringOrNull("errorType")?.let { OperationErrorType.fromCode(it) },
    )
}
