package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome

private const val EVENT_INFERENCE_OUTCOME = "INFERENCE_OUTCOME"
private const val EVENT_TOOL_OUTCOME = "TOOL_OUTCOME"
private const val EVENT_OPERATION_OUTCOME = "OPERATION_OUTCOME"
private const val EVENT_PROVIDER_METRIC = "PROVIDER_METRIC"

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
                else -> error("Unsupported telemetry event type: $eventType")
            },
        )
    }
