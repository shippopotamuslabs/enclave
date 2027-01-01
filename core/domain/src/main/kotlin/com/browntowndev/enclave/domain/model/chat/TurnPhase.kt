package com.browntowndev.enclave.domain.model.chat

/**
 * Stage of an active assistant turn (ENC-1194 slice A).
 *
 * Declaration order is the progression order and is load-bearing:
 * [TurnPhaseTransitions] compares stages by it (via `ordinal`).
 * There is deliberately no tool-execution stage: tool calls happen
 * inside a model step and never move the turn phase.
 */
enum class TurnStage {
    LOADING,
    PROCESSING,
    THINKING,
    GENERATING,
}

/**
 * Typed cause of a [TurnOutcome.Failed] outcome.
 *
 * [Classified] wraps every kind the `ChatInferenceErrorClassifier`
 * in `:core:application` can produce, so a classified failure keeps
 * its classifier kind and
 * correlation identity unchanged. [StreamEndedWithoutTerminal] covers the
 * stream that ended without any terminal event: the inference seam produced
 * no classified failure, so there is no classifier kind to wrap.
 */
sealed interface TurnFailureKind {
    /** A failure already classified by `ChatInferenceErrorClassifier`. */
    data class Classified(
        val kind: ChatInferenceFailureKind,
    ) : TurnFailureKind

    /** The stream ended before any terminal event arrived. */
    data object StreamEndedWithoutTerminal : TurnFailureKind
}

/**
 * Terminal outcome of one assistant message's turn. Settled exactly once.
 */
sealed interface TurnOutcome {
    /** Generation finished and the turn completed normally. */
    data object Finished : TurnOutcome

    /** Generation failed; [failureKind] is the classified (or stream-end) cause. */
    data class Failed(
        val failureKind: TurnFailureKind,
        val correlationId: String? = null,
    ) : TurnOutcome

    /** The user cancelled the turn. */
    data object Cancelled : TurnOutcome

    /** The turn was cut short by interruption (process or stream loss). */
    data object Interrupted : TurnOutcome

    /** Generation completed but the final persistence failed, so nothing was saved. */
    data object NotSaved : TurnOutcome
}

/**
 * Phase of one assistant message's turn (ENC-1194): either [Active] at a
 * [TurnStage], or [Terminal] with a settled [TurnOutcome].
 *
 * The phase is per message. Council turns hold one phase per assistant
 * message; there is no turn-level completion predicate over sibling
 * messages. [Terminal] is absorbing: it has no outgoing transitions.
 *
 * Closed transition table (see [TurnPhaseTransitions]):
 *
 * | From | Event | Result |
 * |---|---|---|
 * | `Active(s)` | `AdvanceTo(t)`, `t` at or after `s` | `Applied(Active(t))` |
 * | `Active(s)` | `AdvanceTo(t)`, `t` before `s` | `Dropped(STAGE_REGRESSION)`, phase unchanged |
 * | `Active(s)` | `Finish` | `Applied(Terminal(Finished))` |
 * | `Active(s)` | `Fail(k, c)` | `Applied(Terminal(Failed(k, c)))` |
 * | `Active(s)` | `Cancel` | `Applied(Terminal(Cancelled))` |
 * | `Active(s)` | `Interrupt` | `Applied(Terminal(Interrupted))` |
 * | `Active(s)` | `CompleteButNotSaved` | `Applied(Terminal(NotSaved))` |
 * | `Active(s)` | `ContentUpdate` | `Applied(Active(s))`, phase unchanged |
 * | `Terminal(o)` | any event | `Dropped(TERMINAL_PHASE)`, phase unchanged |
 */
sealed interface TurnPhase {
    /** `true` only for [Terminal]; a terminal phase never changes again. */
    val isTerminal: Boolean
        get() = this is Terminal

    /** The turn is still running at [stage]. */
    data class Active(
        val stage: TurnStage,
    ) : TurnPhase

    /** The turn has settled with [outcome] and accepts no further events. */
    data class Terminal(
        val outcome: TurnOutcome,
    ) : TurnPhase
}

/** Persisted [MessageState] for an active [stage]. */
fun TurnStage.toMessageState(): MessageState =
    when (this) {
        TurnStage.LOADING -> MessageState.ENGINE_LOADING
        TurnStage.PROCESSING -> MessageState.PROCESSING
        TurnStage.THINKING -> MessageState.THINKING
        TurnStage.GENERATING -> MessageState.GENERATING
    }

/**
 * Stable persisted code for a [TurnFailureKind] (slice G): the classified
 * kind's enum name, or TRANSPORT_FAILURE for a stream that ended without a
 * terminal event (the classifier maps stream-end loss to TRANSPORT_FAILURE).
 */
fun TurnFailureKind.stableCode(): String =
    when (this) {
        is TurnFailureKind.Classified -> kind.name
        TurnFailureKind.StreamEndedWithoutTerminal -> ChatInferenceFailureKind.TRANSPORT_FAILURE.name
    }

/**
 * Durable [MessageState] for a terminal [TurnOutcome] (slice G):
 * Finished-&gt;COMPLETE, Failed-&gt;FAILED, Cancelled-&gt;CANCELLED,
 * Interrupted-&gt;FAILED (a dead turn must never read back as success).
 * NotSaved is non-durable by definition: it maps to PROCESSING so the row
 * stays reconciler-owned; the persist path never writes a NotSaved row.
 */
fun TurnOutcome.persistedMessageState(): MessageState =
    when (this) {
        TurnOutcome.Finished -> MessageState.COMPLETE
        is TurnOutcome.Failed -> MessageState.FAILED
        TurnOutcome.Cancelled -> MessageState.CANCELLED
        TurnOutcome.Interrupted -> MessageState.FAILED
        TurnOutcome.NotSaved -> MessageState.PROCESSING
    }

/**
 * Stable persisted failure-kind code for a [TurnOutcome] (slice G), or null
 * when the outcome carries no failure. Interrupted persists as INTERRUPTED
 * so a dead turn stays distinguishable from a transport failure durably
 * (chomp fix; stored as a string, older readers parse it as UNKNOWN).
 */
fun TurnOutcome.persistedFailureKindCode(): String? =
    when (this) {
        is TurnOutcome.Failed -> failureKind.stableCode()
        TurnOutcome.Interrupted -> ChatInferenceFailureKind.INTERRUPTED.name
        else -> null
    }

/** Parses a persisted failure-kind code; null when absent or unrecognized. */
fun failureKindFromCodeOrNull(code: String?): ChatInferenceFailureKind? =
    ChatInferenceFailureKind.entries.firstOrNull { it.name.equals(code, ignoreCase = true) }

/**
 * Persisted failure correlation id for a [TurnOutcome] (ENC-1474), or null
 * when the outcome carries no failure reference. Only [TurnOutcome.Failed]
 * carries one; Interrupted has no classified failure to reference.
 */
fun TurnOutcome.persistedFailureCorrelationId(): String? =
    when (this) {
        is TurnOutcome.Failed -> correlationId
        else -> null
    }

/** Parses a persisted failure-kind code; unknown codes read as [ChatInferenceFailureKind.UNKNOWN]. */
fun failureKindFromCode(code: String?): ChatInferenceFailureKind =
    failureKindFromCodeOrNull(code) ?: ChatInferenceFailureKind.UNKNOWN

/**
 * In-memory [MessageState] for a [phase]. Terminal phases read COMPLETE
 * except Failed/Interrupted, which read FAILED, and Cancelled, which reads
 * CANCELLED (slice G); NotSaved reads COMPLETE in memory only (its row is
 * never persisted — see [TurnOutcome.persistedMessageState]).
 */
fun TurnPhase.toMessageState(): MessageState =
    when (this) {
        is TurnPhase.Active -> stage.toMessageState()
        is TurnPhase.Terminal ->
            when (val outcome = outcome) {
                TurnOutcome.NotSaved -> MessageState.COMPLETE
                else -> outcome.persistedMessageState()
            }
    }

/** Turn phase read from a persisted [MessageState]; terminal states are terminal. */
fun MessageState.toTurnPhase(failureKindCode: String? = null): TurnPhase =
    when (this) {
        MessageState.ENGINE_LOADING -> TurnPhase.Active(TurnStage.LOADING)
        MessageState.PROCESSING -> TurnPhase.Active(TurnStage.PROCESSING)
        MessageState.THINKING -> TurnPhase.Active(TurnStage.THINKING)
        MessageState.GENERATING -> TurnPhase.Active(TurnStage.GENERATING)
        MessageState.COMPLETE -> TurnPhase.Terminal(TurnOutcome.Finished)
        MessageState.FAILED ->
            TurnPhase.Terminal(
                TurnOutcome.Failed(TurnFailureKind.Classified(failureKindFromCode(failureKindCode))),
            )
        MessageState.CANCELLED -> TurnPhase.Terminal(TurnOutcome.Cancelled)
    }

/**
 * Effective phase for a row: the stamped [stamped] phase wins, except a
 * durable terminal row (COMPLETE/FAILED/CANCELLED) is terminal and never
 * renders as generating.
 */
fun resolvedTurnPhase(
    stamped: TurnPhase?,
    state: MessageState,
    failureKindCode: String? = null,
): TurnPhase =
    if (state.isTerminal && stamped !is TurnPhase.Terminal) {
        state.toTurnPhase(failureKindCode)
    } else {
        stamped ?: state.toTurnPhase(failureKindCode)
    }

/**
 * Events a driver can offer to the turn phase. Exactly one terminal event
 * (from [Finish] through [CompleteButNotSaved]) settles a turn; every
 * later event is dropped.
 */
sealed interface TurnPhaseEvent {
    /** Move the active stage to [stage] (same stage is an idempotent move). */
    data class AdvanceTo(
        val stage: TurnStage,
    ) : TurnPhaseEvent

    /** Generation finished normally. */
    data object Finish : TurnPhaseEvent

    /** Generation failed with the classified cause [failureKind]. */
    data class Fail(
        val failureKind: TurnFailureKind,
        val correlationId: String? = null,
    ) : TurnPhaseEvent

    /** The user cancelled the turn. */
    data object Cancel : TurnPhaseEvent

    /** The turn was interrupted (process or stream loss). */
    data object Interrupt : TurnPhaseEvent

    /** Generation completed but final persistence failed. */
    data object CompleteButNotSaved : TurnPhaseEvent

    /**
     * Content or metadata update that never moves the phase (for example
     * attached artifacts, media, step output, or telemetry). It exists so a
     * non-phase generation state has a truthful event: an active phase
     * absorbs it unchanged, a terminal phase drops it observably.
     */
    data object ContentUpdate : TurnPhaseEvent
}

/** Why a [TurnPhaseTransition.Dropped] kept the phase unchanged. */
enum class TurnPhaseDropReason {
    /** The phase was already [TurnPhase.Terminal]; terminal phases absorb every event. */
    TERMINAL_PHASE,

    /** `AdvanceTo` named a stage before the current stage; stages never regress. */
    STAGE_REGRESSION,

    /** The event named a message with no accumulator; nothing was settled for it. */
    UNKNOWN_MESSAGE,
}

/**
 * Result of offering a [TurnPhaseEvent] to a [TurnPhase].
 *
 * [Dropped] is observable on purpose: the caller (the future `TurnSession`
 * owner, slice B) keeps the unchanged [Dropped.phase] and can log the drop
 * with its [Dropped.event] and [Dropped.reason] instead of the event
 * vanishing silently.
 */
sealed interface TurnPhaseTransition {
    /** The event applied; [phase] is the new phase. */
    data class Applied(
        val phase: TurnPhase,
    ) : TurnPhaseTransition

    /** The event was dropped; [phase] is the unchanged phase. */
    data class Dropped(
        val phase: TurnPhase,
        val event: TurnPhaseEvent,
        val reason: TurnPhaseDropReason,
    ) : TurnPhaseTransition
}

/**
 * Pure transition function for [TurnPhase]: the closed table documented on
 * [TurnPhase], with no state and no I/O.
 *
 * Stage progression follows the existing accumulator semantics: canonical
 * generation states advance LOADING, PROCESSING, THINKING, GENERATING.
 * `applyProcessing` refuses to pull a THINKING message back to PROCESSING,
 * always. It refuses to pull a GENERATING message back only when content
 * or thinking exists; an empty GENERATING message (no content and no
 * thinking) resets to PROCESSING. Slice B must consciously map that
 * empty-reset case. Otherwise a regression is dropped (and observable),
 * never applied. One known producer quirk this exposes: the image path
 * emits an upfront `Processing` before the service emits `EngineLoading`;
 * that `EngineLoading` arrives as a regression and drops.
 *
 * The first terminal event wins. A `Finished` turn whose save then fails
 * must be settled with `CompleteButNotSaved` as its one terminal event
 * (the driver controls which terminal event it offers); once settled, the
 * other terminal event drops.
 */
object TurnPhaseTransitions {
    /** Applies [event] to [phase] per the closed table on [TurnPhase]. */
    fun transition(
        phase: TurnPhase,
        event: TurnPhaseEvent,
    ): TurnPhaseTransition =
        when (phase) {
            is TurnPhase.Terminal ->
                TurnPhaseTransition.Dropped(
                    phase = phase,
                    event = event,
                    reason = TurnPhaseDropReason.TERMINAL_PHASE,
                )

            is TurnPhase.Active ->
                when (event) {
                    is TurnPhaseEvent.AdvanceTo ->
                        if (event.stage.ordinal >= phase.stage.ordinal) {
                            TurnPhaseTransition.Applied(TurnPhase.Active(event.stage))
                        } else {
                            TurnPhaseTransition.Dropped(
                                phase = phase,
                                event = event,
                                reason = TurnPhaseDropReason.STAGE_REGRESSION,
                            )
                        }

                    TurnPhaseEvent.Finish ->
                        TurnPhaseTransition.Applied(TurnPhase.Terminal(TurnOutcome.Finished))

                    is TurnPhaseEvent.Fail ->
                        TurnPhaseTransition.Applied(
                            TurnPhase.Terminal(
                                TurnOutcome.Failed(
                                    failureKind = event.failureKind,
                                    correlationId = event.correlationId,
                                ),
                            ),
                        )

                    TurnPhaseEvent.Cancel ->
                        TurnPhaseTransition.Applied(TurnPhase.Terminal(TurnOutcome.Cancelled))

                    TurnPhaseEvent.Interrupt ->
                        TurnPhaseTransition.Applied(TurnPhase.Terminal(TurnOutcome.Interrupted))

                    TurnPhaseEvent.CompleteButNotSaved ->
                        TurnPhaseTransition.Applied(TurnPhase.Terminal(TurnOutcome.NotSaved))

                    TurnPhaseEvent.ContentUpdate ->
                        TurnPhaseTransition.Applied(phase)
                }
        }
}
