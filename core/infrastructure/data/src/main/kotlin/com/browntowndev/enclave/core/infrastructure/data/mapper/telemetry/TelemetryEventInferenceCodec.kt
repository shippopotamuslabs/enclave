package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.util.stringOrNull
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import java.math.BigDecimal

internal fun redactInferenceOutcome(outcome: InferenceOutcome): InferenceOutcome =
    outcome.copy(errorMessage = TelemetryPayloadRedactor.redact(outcome.errorMessage))

internal fun encodeInferenceOutcome(outcome: InferenceOutcome): String =
    buildJsonObject {
        put("eventId", JsonPrimitive(outcome.eventId))
        put("timestampMs", JsonPrimitive(outcome.timestampMs))
        put("provider", JsonPrimitive(outcome.provider))
        put("modelId", JsonPrimitive(outcome.modelId))
        put("latencyMs", JsonPrimitive(outcome.latencyMs))
        outcome.tokenCount?.let { put("tokenCount", JsonPrimitive(it)) }
        outcome.costUsd?.let { put("costUsd", JsonPrimitive(it.toPlainString())) }
        put("success", JsonPrimitive(outcome.success))
        outcome.errorMessage?.let { put("errorMessage", JsonPrimitive(it)) }
        put("severity", JsonPrimitive(outcome.severity.name))
        outcome.failureClass?.let { put("failureClass", JsonPrimitive(it.name)) }
        outcome.errorType?.let { put("errorType", JsonPrimitive(it.code)) }
    }.toString()

internal fun decodeInferenceOutcome(payloadJson: String): InferenceOutcome {
    val json = telemetryJson.parseToJsonElement(payloadJson).jsonObject
    return InferenceOutcome(
        eventId = json.string("eventId"),
        timestampMs = json.long("timestampMs"),
        provider = json.string("provider"),
        modelId = json.string("modelId"),
        latencyMs = json.long("latencyMs"),
        tokenCount = json.intOrNull("tokenCount"),
        costUsd = json.stringOrNull("costUsd")?.let { BigDecimal(it) },
        success = json.boolean("success"),
        errorMessage = json.stringOrNull("errorMessage"),
        severity = TelemetrySeverity.valueOf(json.string("severity")),
        failureClass =
            json.stringOrNull("failureClass")?.let {
                runCatching { FailureClassification.valueOf(it) }.getOrNull()
            },
        errorType = json.stringOrNull("errorType")?.let { OperationErrorType.fromCode(it) },
    )
}
