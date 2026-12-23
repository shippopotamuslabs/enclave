package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.util.stringOrNull
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

internal fun redactOperationOutcome(outcome: OperationOutcome): OperationOutcome =
    outcome.copy(
        operationName = TelemetryPayloadRedactor.redact(outcome.operationName).orEmpty(),
        errorMessage = TelemetryPayloadRedactor.redact(outcome.errorMessage),
        correlationId = TelemetryPayloadRedactor.redact(outcome.correlationId),
    )

internal fun encodeOperationOutcome(outcome: OperationOutcome): String =
    buildJsonObject {
        put("eventId", JsonPrimitive(outcome.eventId))
        put("timestampMs", JsonPrimitive(outcome.timestampMs))
        put("operationName", JsonPrimitive(outcome.operationName))
        put("outcome", JsonPrimitive(outcome.outcome.code))
        outcome.failureClass?.let { put("failureClass", JsonPrimitive(it.name)) }
        outcome.errorType?.let { put("errorType", JsonPrimitive(it.code)) }
        outcome.errorMessage?.let { put("errorMessage", JsonPrimitive(it)) }
        outcome.latencyMs?.let { put("latencyMs", JsonPrimitive(it)) }
        outcome.retryAttempt?.let { put("retryAttempt", JsonPrimitive(it)) }
        outcome.isTerminal?.let { put("isTerminal", JsonPrimitive(it)) }
        outcome.correlationId?.let { put("correlationId", JsonPrimitive(it)) }
        outcome.sessionId?.let { put("sessionId", JsonPrimitive(it)) }
        outcome.installIdHash?.let { put("installIdHash", JsonPrimitive(it)) }
        outcome.appVersion?.let { put("appVersion", JsonPrimitive(it)) }
    }.toString()

internal fun decodeOperationOutcome(payloadJson: String): OperationOutcome {
    val json = telemetryJson.parseToJsonElement(payloadJson).jsonObject
    return OperationOutcome(
        eventId = json.string("eventId"),
        timestampMs = json.long("timestampMs"),
        operationName = json.string("operationName"),
        outcome = OperationOutcomeKind.fromCode(json.stringOrNull("outcome").orEmpty()),
        failureClass =
            json.stringOrNull("failureClass")?.let {
                runCatching { FailureClassification.valueOf(it) }.getOrNull()
            },
        errorType = json.stringOrNull("errorType")?.let { OperationErrorType.fromCode(it) },
        errorMessage = json.stringOrNull("errorMessage"),
        latencyMs = json.longOrNull("latencyMs"),
        retryAttempt = json.intOrNull("retryAttempt"),
        isTerminal = json.booleanOrNull("isTerminal"),
        correlationId = json.stringOrNull("correlationId"),
        sessionId = json.stringOrNull("sessionId"),
        installIdHash = json.stringOrNull("installIdHash"),
        appVersion = json.stringOrNull("appVersion"),
    )
}
