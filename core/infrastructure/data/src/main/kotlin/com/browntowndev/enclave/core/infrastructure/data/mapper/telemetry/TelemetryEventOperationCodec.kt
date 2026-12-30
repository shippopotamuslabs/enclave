package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.util.stringOrNull
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryAppVersion
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryExceptionClass
import com.browntowndev.enclave.domain.model.telemetry.TelemetryExceptionMessage
import com.browntowndev.enclave.domain.model.telemetry.TelemetryInstallIdHash
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySessionId
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

internal fun redactOperationOutcome(outcome: OperationOutcome): OperationOutcome {
    val isExceptional = outcome.effectiveFailureClass == FailureClassification.EXCEPTIONAL
    val exceptionClass =
        if (isExceptional) {
            TelemetryPayloadRedactor.redact(outcome.exceptionClass?.value)?.takeIf { it.isNotBlank() }?.let(::TelemetryExceptionClass)
        } else {
            null
        }
    val exceptionMessage =
        if (isExceptional) {
            outcome.exceptionMessage?.value
                ?.let(TelemetryPiiScrubber::scrub)
                ?.take(TelemetryPiiScrubber.MAX_EXCEPTION_MESSAGE_CHARS)
                ?.takeIf { it.isNotBlank() }
                ?.let(::TelemetryExceptionMessage)
        } else {
            null
        }
    return outcome.copy(
        operationName = OperationName(TelemetryPayloadRedactor.redact(outcome.operationName.value).orEmpty()),
        correlationId = TelemetryPayloadRedactor.redact(outcome.correlationId?.value)?.let(::CorrelationId),
        exceptionClass = exceptionClass,
        exceptionMessage = exceptionMessage,
    )
}

internal fun encodeOperationOutcome(outcome: OperationOutcome): String =
    buildJsonObject {
        put("eventId", JsonPrimitive(outcome.eventId.value))
        put("timestampMs", JsonPrimitive(outcome.timestampMs))
        put("operationName", JsonPrimitive(outcome.operationName.value))
        put("outcome", JsonPrimitive(outcome.outcome.code))
        outcome.errorType?.let { put("errorType", JsonPrimitive(it.code)) }
        outcome.latencyMs?.let { put("latencyMs", JsonPrimitive(it)) }
        outcome.retryAttempt?.let { put("retryAttempt", JsonPrimitive(it)) }
        outcome.isTerminal?.let { put("isTerminal", JsonPrimitive(it)) }
        outcome.correlationId?.let { put("correlationId", JsonPrimitive(it.value)) }
        outcome.sessionId?.let { put("sessionId", JsonPrimitive(it.value)) }
        outcome.installIdHash?.let { put("installIdHash", JsonPrimitive(it.value)) }
        outcome.appVersion?.let { put("appVersion", JsonPrimitive(it.value)) }
        if (outcome.effectiveFailureClass == FailureClassification.EXCEPTIONAL) {
            outcome.exceptionClass?.let { put("exceptionClass", JsonPrimitive(it.value)) }
            outcome.exceptionMessage?.let { put("exceptionMessage", JsonPrimitive(it.value)) }
        }
    }.toString()

internal fun decodeOperationOutcome(payloadJson: String): OperationOutcome {
    val json = telemetryJson.parseToJsonElement(payloadJson).jsonObject
    // Legacy "failureClass" and "errorMessage" JSON keys (pre-ENC-1283) are intentionally ignored on decode.
    return OperationOutcome(
        eventId = TelemetryEventId(json.string("eventId")),
        timestampMs = json.long("timestampMs"),
        operationName = OperationName(json.string("operationName")),
        outcome = OperationOutcomeKind.fromCode(json.stringOrNull("outcome").orEmpty()),
        errorType = json.stringOrNull("errorType")?.let { OperationErrorType.fromCode(it) },
        latencyMs = json.longOrNull("latencyMs"),
        retryAttempt = json.intOrNull("retryAttempt"),
        isTerminal = json.booleanOrNull("isTerminal"),
        correlationId = json.stringOrNull("correlationId")?.let(::CorrelationId),
        sessionId = json.stringOrNull("sessionId")?.let(::TelemetrySessionId),
        installIdHash = json.stringOrNull("installIdHash")?.let(::TelemetryInstallIdHash),
        appVersion = json.stringOrNull("appVersion")?.let(::TelemetryAppVersion),
        exceptionClass = json.stringOrNull("exceptionClass")?.let(::TelemetryExceptionClass),
        exceptionMessage = json.stringOrNull("exceptionMessage")?.let(::TelemetryExceptionMessage),
    )
}
