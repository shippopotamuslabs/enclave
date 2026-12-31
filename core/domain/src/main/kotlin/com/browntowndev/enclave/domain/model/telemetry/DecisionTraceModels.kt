package com.browntowndev.enclave.domain.model.telemetry

import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.EndpointProbeResult
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState

/** Trace point carried by a [DecisionTraceOutcome] (ENC-1354). */
enum class DecisionTracePoint {
    GATE_ENTRY,
    GATE_EXIT,
    CHECK_STARTED,
    CHECK_OUTCOME,
    CHECK_DISCARDED,
    GRACE_STORE,
    STATE_TRANSITION,
    DENIAL_REPORTED,
    TURN_INPUTS,
    TURN_VERDICT,
    SURFACE_OBSERVED,
}

/** Surface that emitted a [DecisionTraceOutcome] (ENC-1354). */
enum class DecisionSurface {
    STARTUP_GATE,
    CHAT_TURN,
    WORKBENCH_SHEET,
    SESSION_COORDINATOR,
    SESSION_GATE,
    WORKING_DIFF_GATE,
    CODING_TOOL_GATE,
    ENTITLEMENT_PORT,
}

/** Bounded entitlement state kind for decision traces (ENC-1354). */
enum class EntitlementStateKind {
    ENTITLED,
    NOT_ENTITLED,
    CHECKING,
    ERROR,
    SIGNED_OUT,
}

/** Maps an [EntitlementState] onto its bounded trace kind (ENC-1354). */
fun EntitlementState.toTraceKind(): EntitlementStateKind =
    when (this) {
        is EntitlementState.Entitled -> EntitlementStateKind.ENTITLED
        EntitlementState.NotEntitled -> EntitlementStateKind.NOT_ENTITLED
        EntitlementState.Checking -> EntitlementStateKind.CHECKING
        EntitlementState.Error -> EntitlementStateKind.ERROR
        EntitlementState.SignedOut -> EntitlementStateKind.SIGNED_OUT
    }

/** What started an entitlement check (ENC-1354). */
enum class CheckTrigger {
    AUTH_STATE,
    INIT,
    EXPLICIT_RETRY,
    AUTO_RETRY,
}

/** Why an entitlement state transition happened (ENC-1354). */
enum class StateTransitionCause {
    CHECK_STARTED,
    VERDICT_ENTITLED,
    VERDICT_NOT_ENTITLED,
    GRACE_FALLBACK,
    CHECK_FAILED,
    DENIAL,
    AUTH_SIGNED_OUT,
}

/** Grace-store outcome carried by a `GRACE_STORE` trace point (ENC-1354). */
enum class GraceOutcome {
    READ_HIT,
    READ_MISS,
    WRITE_SUCCESS,
    WRITE_FAILURE,
    CLEAR_SUCCESS,
    CLEAR_FAILURE,
}

/** Document-path verdict for a chat turn (ENC-1354). */
enum class DocumentPathVerdict {
    CAC_DOCUMENT_PATH,
    DOCGEN_PATH,
}

/** Per-chat document-route pinning observed at turn preparation (ENC-1354). */
enum class DecisionPinning {
    NONE,
    PINNED_CAC,
    PINNED_DOCGEN,
}

/** Denial kind that routed the user away from the signed-in surface (ENC-1354). */
enum class DecisionDenialKind {
    SUBSCRIPTION_REQUIRED,
    UNAUTHENTICATED,
}

/** Single input that blocked a gate when the gate did not allow the action. */
enum class GateBlockReason {
    LOADING,
    ENVIRONMENT_NOT_PUBLISHED,
    NO_ENVIRONMENT_SELECTED,
    REPO_PICKER_STEP,
    ACCESS_NOT_LIVE,
}

/**
 * One bounded decision trace record (ENC-1354): why a gate or routing
 * decision landed where it did. Severity is always [TelemetrySeverity.INFO]
 * because a trace is an observation, never a failure classification.
 * Every field except identity/point/surface is nullable so each trace
 * point carries only the inputs it actually observed.
 */
data class DecisionTraceOutcome(
    override val eventId: TelemetryEventId,
    override val timestampMs: Long,
    val point: DecisionTracePoint,
    val surface: DecisionSurface,
    val correlationId: CorrelationId? = null,
    val entitlementStateKind: EntitlementStateKind? = null,
    val previousStateKind: EntitlementStateKind? = null,
    val cacAccess: CacAccess? = null,
    val probeResult: EndpointProbeResult? = null,
    val configId: DecisionConfigId? = null,
    val modelId: TelemetryModelId? = null,
    val isLocal: Boolean? = null,
    val settled: Boolean? = null,
    val pinning: DecisionPinning? = null,
    val verdict: DocumentPathVerdict? = null,
    val trigger: CheckTrigger? = null,
    val generation: Long? = null,
    val retryAttempt: Int? = null,
    val latencyMs: Long? = null,
    val failureReason: DecisionFailureReason? = null,
    val graceOutcome: GraceOutcome? = null,
    val denialKind: DecisionDenialKind? = null,
    val transitionCause: StateTransitionCause? = null,
    val gateAllowed: Boolean? = null,
    val gateBlockReason: GateBlockReason? = null,
) : TelemetryEvent {
    override val severity: TelemetrySeverity
        get() = TelemetrySeverity.INFO
}
