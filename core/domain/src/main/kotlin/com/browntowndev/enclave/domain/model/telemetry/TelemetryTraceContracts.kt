package com.browntowndev.enclave.domain.model.telemetry

/**
 * Phase-2 trace contract types (ENC-1283). Declared only in Slice 1;
 * tracing emission is wired in a subsequent slice.
 */
enum class SpanKind(
    val wireName: String,
) {
    AGENT_TURN("agent.turn"),
    PROXY_REQUEST("proxy.request"),
    OUTBOX_FLUSH("outbox.flush"),
}

/**
 * Strictly typed span attributes. No raw `String`, `CharSequence`,
 * `Throwable`, or `Any` properties are permitted on any subtype.
 */
sealed interface SpanAttribute {
    data class Operation(
        val name: OperationName,
    ) : SpanAttribute

    data class Provider(
        val name: TelemetryProviderName,
    ) : SpanAttribute

    data class Model(
        val id: TelemetryModelId,
    ) : SpanAttribute

    data class Outcome(
        val kind: OperationOutcomeKind,
    ) : SpanAttribute

    data class ErrorType(
        val type: OperationErrorType,
    ) : SpanAttribute

    data class LatencyMs(
        val value: Long,
    ) : SpanAttribute

    data class RetryAttempt(
        val value: Int,
    ) : SpanAttribute

    data class TokenCount(
        val value: Int,
    ) : SpanAttribute

    data class IsTerminal(
        val value: Boolean,
    ) : SpanAttribute
}

data class TraceSpan(
    val kind: SpanKind,
    val attributes: List<SpanAttribute> = emptyList(),
)

/**
 * Bounded reason marking a span's block as failed with an expected
 * (handled) outcome (ENC-1294). Wraps the closed [OperationErrorType]
 * taxonomy, which owns failure classification by construction; spans
 * never carry raw strings or exceptions.
 */
@JvmInline
value class OutcomeFailureReason(
    val errorType: OperationErrorType,
)
