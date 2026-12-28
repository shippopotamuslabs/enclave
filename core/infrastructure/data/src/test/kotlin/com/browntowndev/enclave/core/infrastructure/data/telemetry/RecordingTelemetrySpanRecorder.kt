package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.domain.model.telemetry.OutcomeFailureReason
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan

/**
 * Recording [StartedTelemetrySpan]: captures failure marks and end calls.
 * Child spans inherit the parent trace id, mirroring the OTel SDK.
 */
class RecordingStartedTelemetrySpan(
    val span: TraceSpan,
    val parent: TelemetryTraceParent?,
    override val traceId: String,
    override val spanId: String,
) : StartedTelemetrySpan {
    var markedFailure: OutcomeFailureReason? = null
        private set

    var endCount: Int = 0
        private set

    var cancelledEndCount: Int = 0
        private set

    override fun markFailure(reason: OutcomeFailureReason) {
        if (markedFailure == null) {
            markedFailure = reason
        }
    }

    override fun end() {
        endCount++
    }

    override fun endCancelled() {
        cancelledEndCount++
    }
}

/** Recording [TelemetrySpanRecorder] fake with deterministic hex ids (ENC-1294). */
class RecordingTelemetrySpanRecorder : TelemetrySpanRecorder {
    val startedSpans = mutableListOf<RecordingStartedTelemetrySpan>()

    private var nextId: Long = 0

    override fun start(
        span: TraceSpan,
        parent: TelemetryTraceParent?,
    ): StartedTelemetrySpan {
        nextId++
        val started =
            RecordingStartedTelemetrySpan(
                span = span,
                parent = parent,
                traceId = parent?.traceId ?: "%032x".format(nextId),
                spanId = "%016x".format(nextId),
            )
        startedSpans += started
        return started
    }
}
