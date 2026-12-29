package com.browntowndev.enclave.application.telemetry

import com.browntowndev.enclave.domain.model.telemetry.OutcomeFailureReason
import kotlinx.coroutines.currentCoroutineContext
import kotlin.coroutines.CoroutineContext

/**
 * Coroutine-context carrier installed by `Telemetry.trace` (ENC-1294).
 * [TelemetryImpl] stamps [traceId]/[spanId] onto every event emitted
 * inside the traced block so outbox log records correlate with the
 * span in Tempo; [markFailure] records a bounded expected-failure
 * outcome on the active span without attaching exceptions or strings.
 */
class TelemetryTraceElement(
    val traceId: String,
    val spanId: String,
    private val failureMarker: (OutcomeFailureReason) -> Unit,
) : CoroutineContext.Element {
    override val key: CoroutineContext.Key<*> = Key

    fun markFailure(reason: OutcomeFailureReason) = failureMarker(reason)

    companion object Key : CoroutineContext.Key<TelemetryTraceElement>
}

/**
 * Marks the span active in the current coroutine context (installed by
 * `Telemetry.trace`) as failed with a bounded expected-failure
 * [reason]. No-op outside a traced block.
 */
suspend fun markActiveTraceFailure(reason: OutcomeFailureReason) {
    currentCoroutineContext()[TelemetryTraceElement]?.markFailure(reason)
}
