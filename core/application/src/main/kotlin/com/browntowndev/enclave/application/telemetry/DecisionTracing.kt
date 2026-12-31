package com.browntowndev.enclave.application.telemetry

import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.EndpointProbeResult
import com.browntowndev.enclave.domain.model.telemetry.CheckTrigger
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.DecisionConfigId
import com.browntowndev.enclave.domain.model.telemetry.DecisionDenialKind
import com.browntowndev.enclave.domain.model.telemetry.DecisionFailureReason
import com.browntowndev.enclave.domain.model.telemetry.DecisionPinning
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.DocumentPathVerdict
import com.browntowndev.enclave.domain.model.telemetry.EntitlementStateKind
import com.browntowndev.enclave.domain.model.telemetry.GateBlockReason
import com.browntowndev.enclave.domain.model.telemetry.GraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.StateTransitionCause
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryModelId
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.CancellationException
import java.util.UUID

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
 * The single decision-trace factory (ENC-1354 correction): call sites pass
 * [point], [surface], and only the fields they observed; the factory fills
 * the event id and timestamp from [clock] (system clock by default).
 */
// ENC-1354 (LongParameterList): one bounded field per trace observation;
// grouping would hide which inputs a site actually observed.
@Suppress("LongParameterList")
fun decisionTrace(
    clock: Clock = SystemClock(),
    point: DecisionTracePoint,
    surface: DecisionSurface,
    correlationId: CorrelationId? = null,
    entitlementStateKind: EntitlementStateKind? = null,
    previousStateKind: EntitlementStateKind? = null,
    cacAccess: CacAccess? = null,
    probeResult: EndpointProbeResult? = null,
    configId: DecisionConfigId? = null,
    modelId: TelemetryModelId? = null,
    isLocal: Boolean? = null,
    settled: Boolean? = null,
    pinning: DecisionPinning? = null,
    verdict: DocumentPathVerdict? = null,
    trigger: CheckTrigger? = null,
    generation: Long? = null,
    retryAttempt: Int? = null,
    latencyMs: Long? = null,
    failureReason: DecisionFailureReason? = null,
    graceOutcome: GraceOutcome? = null,
    denialKind: DecisionDenialKind? = null,
    transitionCause: StateTransitionCause? = null,
    gateAllowed: Boolean? = null,
    gateBlockReason: GateBlockReason? = null,
): DecisionTraceOutcome =
    DecisionTraceOutcome(
        eventId = TelemetryEventId(UUID.randomUUID().toString()),
        timestampMs = clock.currentTimeMillis(),
        point = point,
        surface = surface,
        correlationId = correlationId,
        entitlementStateKind = entitlementStateKind,
        previousStateKind = previousStateKind,
        cacAccess = cacAccess,
        probeResult = probeResult,
        configId = configId,
        modelId = modelId,
        isLocal = isLocal,
        settled = settled,
        pinning = pinning,
        verdict = verdict,
        trigger = trigger,
        generation = generation,
        retryAttempt = retryAttempt,
        latencyMs = latencyMs,
        failureReason = failureReason,
        graceOutcome = graceOutcome,
        denialKind = denialKind,
        transitionCause = transitionCause,
        gateAllowed = gateAllowed,
        gateBlockReason = gateBlockReason,
    )

/**
 * Ungated DECISION-level emission (ENC-1354 correction): swallows emission
 * failures into [onFailure] so tracing can never fail the traced action.
 * [CancellationException] always propagates.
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
 * Level-gated decision-trace emission (ENC-1354), kept for the port's
 * VERBOSE sites. A `VERBOSE` event is skipped when [isVerboseEnabled]
 * returns false; the flag check happens only here, never as a behavior
 * branch at the call site.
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
