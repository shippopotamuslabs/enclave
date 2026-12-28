package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.domain.model.telemetry.OutcomeFailureReason
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan

/**
 * Starts and finishes typed telemetry spans (ENC-1294) behind a seam with
 * no OpenTelemetry types, so [TelemetryImpl] stays SDK-free and unit tests
 * can record span lifecycles. The production implementation lives beside
 * the OTel emitter (`OtelTelemetrySpanRecorder`); finished spans persist
 * through the SDK disk buffer and export to `otelProxy` `/v1/traces`
 * under the same consent gate as logs and metrics.
 */
interface TelemetrySpanRecorder {
    fun start(
        span: TraceSpan,
        parent: TelemetryTraceParent? = null,
    ): StartedTelemetrySpan
}

/** Parent span identity for nesting: a parent always carries both ids. */
data class TelemetryTraceParent(
    val traceId: String,
    val spanId: String,
)

/**
 * One in-flight span. [markFailure] records a bounded expected-failure
 * outcome (never an exception; first mark wins so a typed in-block reason
 * is never overwritten by a later generic one). [end] finishes the span
 * exactly once; [endCancelled] finishes a cancelled span without
 * stamping a success outcome.
 */
interface StartedTelemetrySpan {
    val traceId: String
    val spanId: String

    fun markFailure(reason: OutcomeFailureReason)

    fun end()

    fun endCancelled()
}
