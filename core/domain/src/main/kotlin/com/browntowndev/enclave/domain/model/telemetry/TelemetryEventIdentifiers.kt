package com.browntowndev.enclave.domain.model.telemetry

/** Zero-cost identifier and wire-string wrappers for [TelemetryEvent] and [SpanAttribute] (ENC-1283). */
@JvmInline
value class TelemetryEventId(
    val value: String,
)

@JvmInline
value class OperationName(
    val value: String,
)

@JvmInline
value class CorrelationId(
    val value: String,
)

@JvmInline
value class TelemetryProviderName(
    val value: String,
)

@JvmInline
value class TelemetryModelId(
    val value: String,
)

@JvmInline
value class TelemetryBaseUrl(
    val value: String,
)

@JvmInline
value class TelemetryToolName(
    val value: String,
)

@JvmInline
value class TelemetryMetricName(
    val value: String,
)

@JvmInline
value class TelemetrySessionId(
    val value: String,
)

@JvmInline
value class TelemetryInstallIdHash(
    val value: String,
)

@JvmInline
value class TelemetryAppVersion(
    val value: String,
)

@JvmInline
value class TelemetryExceptionClass(
    val value: String,
)

@JvmInline
value class TelemetryExceptionMessage(
    val value: String,
)

@JvmInline
value class DecisionConfigId(
    val value: String,
)

@JvmInline
value class DecisionFailureReason(
    val value: String,
)
