package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.domain.model.telemetry.ExceptionRecord
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal

private const val EVENT_INFERENCE_OUTCOME = "INFERENCE_OUTCOME"
private const val EVENT_TOOL_OUTCOME = "TOOL_OUTCOME"
private const val EVENT_OPERATION_OUTCOME = "OPERATION_OUTCOME"
private const val EVENT_EXCEPTION_RECORD = "EXCEPTION_RECORD"
private const val EVENT_PROVIDER_METRIC = "PROVIDER_METRIC"

private val telemetryJson =
    Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

fun InferenceOutcome.toEntity(): TelemetryEventEntity =
    TelemetryEventEntity(
        id = eventId,
        eventType = EVENT_INFERENCE_OUTCOME,
        timestampMs = timestampMs,
        severity = severity.name,
        payloadJson = encodeInferenceOutcome(redactInferenceOutcome(this)),
    )

fun OperationOutcome.toEntity(): TelemetryEventEntity =
    TelemetryEventEntity(
        id = eventId,
        eventType = EVENT_OPERATION_OUTCOME,
        timestampMs = timestampMs,
        severity = severity.name,
        payloadJson = encodeOperationOutcome(redactOperationOutcome(this)),
    )

fun ToolOutcome.toEntity(): TelemetryEventEntity =
    TelemetryEventEntity(
        id = eventId,
        eventType = EVENT_TOOL_OUTCOME,
        timestampMs = timestampMs,
        severity = severity.name,
        payloadJson = encodeToolOutcome(redactToolOutcome(this)),
    )

fun ExceptionRecord.toEntity(): TelemetryEventEntity =
    TelemetryEventEntity(
        id = eventId,
        eventType = EVENT_EXCEPTION_RECORD,
        timestampMs = timestampMs,
        severity = severity.name,
        payloadJson = encodeExceptionRecord(redactExceptionRecord(this)),
    )

fun ProviderMetric.toEntity(): TelemetryEventEntity =
    TelemetryEventEntity(
        id = eventId,
        eventType = EVENT_PROVIDER_METRIC,
        timestampMs = timestampMs,
        severity = severity.name,
        payloadJson = encodeProviderMetric(redactProviderMetric(this)),
    )

fun TelemetryEventEntity.toDomain(): Any =
    when (eventType) {
        EVENT_INFERENCE_OUTCOME -> decodeInferenceOutcome(payloadJson)
        EVENT_TOOL_OUTCOME -> decodeToolOutcome(payloadJson)
        EVENT_OPERATION_OUTCOME -> decodeOperationOutcome(payloadJson)
        EVENT_EXCEPTION_RECORD -> decodeExceptionRecord(payloadJson)
        EVENT_PROVIDER_METRIC -> decodeProviderMetric(payloadJson)
        else -> error("Unsupported telemetry event type: $eventType")
    }

private fun redactInferenceOutcome(outcome: InferenceOutcome): InferenceOutcome =
    outcome.copy(errorMessage = TelemetryPayloadRedactor.redact(outcome.errorMessage))

private fun redactOperationOutcome(outcome: OperationOutcome): OperationOutcome =
    outcome.copy(
        operationName = TelemetryPayloadRedactor.redact(outcome.operationName).orEmpty(),
        errorMessage = TelemetryPayloadRedactor.redact(outcome.errorMessage),
        correlationId = TelemetryPayloadRedactor.redact(outcome.correlationId),
    )

private fun redactToolOutcome(outcome: ToolOutcome): ToolOutcome =
    outcome.copy(errorMessage = TelemetryPayloadRedactor.redact(outcome.errorMessage))

private fun redactProviderMetric(metric: ProviderMetric): ProviderMetric =
    metric.copy(
        provider = TelemetryPayloadRedactor.redact(metric.provider).orEmpty(),
        metricName = TelemetryPayloadRedactor.redact(metric.metricName).orEmpty(),
        baseUrl = TelemetryPayloadRedactor.redact(metric.baseUrl),
    )

private fun redactExceptionRecord(record: ExceptionRecord): ExceptionRecord =
    record.copy(
        tag = TelemetryPayloadRedactor.redact(record.tag).orEmpty(),
        message = TelemetryPayloadRedactor.redact(record.message).orEmpty(),
        stackTrace = TelemetryPayloadRedactor.redact(record.stackTrace).orEmpty(),
    )

private fun encodeInferenceOutcome(outcome: InferenceOutcome): String =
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

private fun encodeToolOutcome(outcome: ToolOutcome): String =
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

private fun encodeOperationOutcome(outcome: OperationOutcome): String =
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
    }.toString()

private fun encodeExceptionRecord(record: ExceptionRecord): String =
    buildJsonObject {
        put("eventId", JsonPrimitive(record.eventId))
        put("timestampMs", JsonPrimitive(record.timestampMs))
        put("tag", JsonPrimitive(record.tag))
        put("message", JsonPrimitive(record.message))
        put("throwableType", JsonPrimitive(record.throwableType))
        put("stackTrace", JsonPrimitive(record.stackTrace))
        put("severity", JsonPrimitive(record.severity.name))
        put("classification", JsonPrimitive(record.classification.name))
    }.toString()

private fun encodeProviderMetric(metric: ProviderMetric): String =
    buildJsonObject {
        put("eventId", JsonPrimitive(metric.eventId))
        put("timestampMs", JsonPrimitive(metric.timestampMs))
        put("provider", JsonPrimitive(metric.provider))
        put("metricName", JsonPrimitive(metric.metricName))
        put("metricValue", JsonPrimitive(metric.metricValue))
        put("severity", JsonPrimitive(metric.severity.name))
        metric.baseUrl?.let { put("baseUrl", JsonPrimitive(it)) }
    }.toString()

private fun decodeInferenceOutcome(payloadJson: String): InferenceOutcome {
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

private fun decodeToolOutcome(payloadJson: String): ToolOutcome {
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

private fun decodeOperationOutcome(payloadJson: String): OperationOutcome {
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
    )
}

private fun decodeExceptionRecord(payloadJson: String): ExceptionRecord {
    val json = telemetryJson.parseToJsonElement(payloadJson).jsonObject
    return ExceptionRecord(
        eventId = json.string("eventId"),
        timestampMs = json.long("timestampMs"),
        tag = json.string("tag"),
        message = json.string("message"),
        throwableType = json.string("throwableType"),
        stackTrace = json.string("stackTrace"),
        severity = TelemetrySeverity.valueOf(json.string("severity")),
        classification =
            json.stringOrNull("classification")?.let { FailureClassification.valueOf(it) }
                ?: FailureClassification.EXCEPTIONAL,
    )
}

private fun decodeProviderMetric(payloadJson: String): ProviderMetric {
    val json = telemetryJson.parseToJsonElement(payloadJson).jsonObject
    return ProviderMetric(
        eventId = json.string("eventId"),
        timestampMs = json.long("timestampMs"),
        provider = json.string("provider"),
        metricName = json.string("metricName"),
        metricValue = json.double("metricValue"),
        severity = TelemetrySeverity.valueOf(json.string("severity")),
        baseUrl = json.stringOrNull("baseUrl"),
    )
}

private fun JsonObject.string(key: String): String = get(key)?.jsonPrimitive?.contentOrNull.orEmpty()

private fun JsonObject.stringOrNull(key: String): String? = get(key)?.jsonPrimitive?.contentOrNull

private fun JsonObject.long(key: String): Long = get(key)?.jsonPrimitive?.content?.toLong() ?: 0L

private fun JsonObject.intOrNull(key: String): Int? = get(key)?.jsonPrimitive?.content?.toIntOrNull()

private fun JsonObject.double(key: String): Double = get(key)?.jsonPrimitive?.content?.toDouble() ?: 0.0

private fun JsonObject.boolean(key: String): Boolean = get(key)?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false

private fun JsonObject.longOrNull(key: String): Long? = get(key)?.jsonPrimitive?.content?.toLongOrNull()

private fun JsonObject.booleanOrNull(key: String): Boolean? = get(key)?.jsonPrimitive?.content?.toBooleanStrictOrNull()
