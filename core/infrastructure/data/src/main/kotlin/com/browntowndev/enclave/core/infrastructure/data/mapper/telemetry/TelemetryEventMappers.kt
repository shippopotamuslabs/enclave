package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.domain.model.telemetry.DecisionTraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome

private const val EVENT_INFERENCE_OUTCOME = "INFERENCE_OUTCOME"
private const val EVENT_TOOL_OUTCOME = "TOOL_OUTCOME"
private const val EVENT_OPERATION_OUTCOME = "OPERATION_OUTCOME"
private const val EVENT_PROVIDER_METRIC = "PROVIDER_METRIC"
private const val EVENT_DECISION_TRACE_OUTCOME = "DECISION_TRACE_OUTCOME"

// ENC-281: outbox rows persisted before the exception-record path was
// deleted carry this legacy kind. They decode as null (consumed and
// dropped at upload) so they never wedge the batch; no new row is
// ever written with this kind.
internal const val LEGACY_EVENT_EXCEPTION_RECORD = "EXCEPTION_RECORD"

fun InferenceOutcome.toEntity(): TelemetryEventEntity =
    TelemetryEventEntity(
        id = eventId.value,
        eventType = EVENT_INFERENCE_OUTCOME,
        timestampMs = timestampMs,
        severity = severity.name,
        payloadJson = encodeInferenceOutcome(redactInferenceOutcome(this)),
    )

fun OperationOutcome.toEntity(): TelemetryEventEntity =
    TelemetryEventEntity(
        id = eventId.value,
        eventType = EVENT_OPERATION_OUTCOME,
        timestampMs = timestampMs,
        severity = severity.name,
        payloadJson = encodeOperationOutcome(redactOperationOutcome(this)),
    )

fun ToolOutcome.toEntity(): TelemetryEventEntity =
    TelemetryEventEntity(
        id = eventId.value,
        eventType = EVENT_TOOL_OUTCOME,
        timestampMs = timestampMs,
        severity = severity.name,
        payloadJson = encodeToolOutcome(redactToolOutcome(this)),
    )

fun DecisionTraceOutcome.toEntity(): TelemetryEventEntity =
    TelemetryEventEntity(
        id = eventId.value,
        eventType = EVENT_DECISION_TRACE_OUTCOME,
        timestampMs = timestampMs,
        severity = severity.name,
        payloadJson = encodeDecisionTraceOutcome(redactDecisionTraceOutcome(this)),
    )

fun ProviderMetric.toEntity(): TelemetryEventEntity =
    TelemetryEventEntity(
        id = eventId.value,
        eventType = EVENT_PROVIDER_METRIC,
        timestampMs = timestampMs,
        severity = severity.name,
        payloadJson = encodeProviderMetric(redactProviderMetric(this)),
    )

/**
 * The single decode result for an outbox row (ENC-281): every current
 * kind decodes to [Decoded]; legacy exception-record rows become
 * [LegacyDrop] so the emitter consumes and drops them without wedging
 * the batch. Unknown kinds still throw to the emitter's fallback.
 */
sealed interface TelemetryDecodeResult {
    data class Decoded(
        val event: TelemetryEvent,
    ) : TelemetryDecodeResult

    data object LegacyDrop : TelemetryDecodeResult
}

/**
 * Trace correlation stamped onto outbox rows emitted inside a
 * `Telemetry.trace` block (ENC-1294). Stored as `traceId`/`spanId`
 * payload keys — no schema change; unknown keys are ignored by every
 * event decoder and dropped when the emitter re-encodes the payload.
 */
internal data class TelemetryTraceStamp(
    val traceId: String,
    val spanId: String,
)

private const val PAYLOAD_TRACE_ID_KEY = "traceId"
private const val PAYLOAD_SPAN_ID_KEY = "spanId"

internal fun TelemetryEventEntity.withTraceStamp(stamp: TelemetryTraceStamp): TelemetryEventEntity {
    val merged =
        buildJsonObject {
            telemetryJson.parseToJsonElement(payloadJson).jsonObject.forEach { (key, value) -> put(key, value) }
            put(PAYLOAD_TRACE_ID_KEY, JsonPrimitive(stamp.traceId))
            put(PAYLOAD_SPAN_ID_KEY, JsonPrimitive(stamp.spanId))
        }
    return copy(payloadJson = merged.toString())
}

private val TRACE_ID_PATTERN = Regex("^[0-9a-f]{32}$")
private val SPAN_ID_PATTERN = Regex("^[0-9a-f]{16}$")

internal fun TelemetryEventEntity.traceStamp(): TelemetryTraceStamp? =
    runCatching {
        val json = telemetryJson.parseToJsonElement(payloadJson).jsonObject
        // Safe primitive reads: object/array-valued keys decode as absent
        // instead of throwing into the emitter's fallback path.
        fun primitive(key: String): String =
            (json[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
        // OTel ids are lowercase hex by construction and never all-zero;
        // anything else is not a stamp this code wrote, so it never
        // reaches exported attributes.
        val traceId = primitive(PAYLOAD_TRACE_ID_KEY).takeIf { TRACE_ID_PATTERN.matches(it) && it.any { c -> c != '0' } }
            ?: return null
        val spanId = primitive(PAYLOAD_SPAN_ID_KEY).takeIf { SPAN_ID_PATTERN.matches(it) && it.any { c -> c != '0' } }
            ?: return null
        TelemetryTraceStamp(traceId = traceId, spanId = spanId)
    }.getOrNull()

fun TelemetryEventEntity.decode(): TelemetryDecodeResult =
    if (eventType == LEGACY_EVENT_EXCEPTION_RECORD) {
        TelemetryDecodeResult.LegacyDrop
    } else {
        TelemetryDecodeResult.Decoded(
            when (eventType) {
                EVENT_INFERENCE_OUTCOME -> decodeInferenceOutcome(payloadJson)
                EVENT_TOOL_OUTCOME -> decodeToolOutcome(payloadJson)
                EVENT_OPERATION_OUTCOME -> decodeOperationOutcome(payloadJson)
                EVENT_PROVIDER_METRIC -> decodeProviderMetric(payloadJson)
                EVENT_DECISION_TRACE_OUTCOME -> decodeDecisionTraceOutcome(payloadJson)
                else -> error("Unsupported telemetry event type: $eventType")
            },
        )
    }
