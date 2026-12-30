package com.browntowndev.enclave.application.telemetry

import com.browntowndev.enclave.domain.model.telemetry.DecisionTraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan
import kotlinx.coroutines.CancellationException

/** Telemetry that emits nothing and runs blocks inline (ENC-1354). */
object NoopTelemetry : Telemetry {
    override suspend fun emit(event: TelemetryEvent) = Unit

    override suspend fun <T> trace(
        span: TraceSpan,
        block: suspend () -> T,
    ): T = block()
}

/** Decision-trace emission level (ENC-1354): `DECISION` always emits; `VERBOSE` is flag-gated. */
enum class DecisionTraceLevel {
    DECISION,
    VERBOSE,
}

/**
 * Emits one [DecisionTraceOutcome], swallowing emission failures into
 * [onFailure] so a tracing failure can never fail the traced action.
 * [CancellationException] always propagates (ENC-1354).
 */
suspend fun Telemetry.emitDecisionTraceSafely(
    event: DecisionTraceOutcome,
    onFailure: (Throwable) -> Unit = {},
) {
    try {
        emit(event)
    } catch (e: CancellationException) {
        throw e
    } catch (failure: Throwable) {
        try {
            onFailure(failure)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Secondary reporting failure: the trace already failed; swallow.
        }
    }
}

/**
 * Level-gated decision-trace emission (ENC-1354). A `VERBOSE` event is
 * skipped when [isVerboseEnabled] returns false; the flag check happens
 * only here, never as a behavior branch at the call site.
 */
suspend fun Telemetry.emitDecisionTrace(
    event: DecisionTraceOutcome,
    level: DecisionTraceLevel,
    isVerboseEnabled: () -> Boolean,
    onFailure: (Throwable) -> Unit = {},
) {
    if (level == DecisionTraceLevel.VERBOSE && !isVerboseEnabled()) return
    emitDecisionTraceSafely(event, onFailure)
}
