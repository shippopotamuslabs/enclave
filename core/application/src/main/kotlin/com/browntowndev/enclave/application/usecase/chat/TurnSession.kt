package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.TurnFailureKind
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.chat.TurnPhaseEvent
import com.browntowndev.enclave.domain.model.chat.TurnPhaseTransition
import com.browntowndev.enclave.domain.model.chat.TurnPhaseTransitions
import com.browntowndev.enclave.domain.model.chat.TurnStage
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Builds [TurnSession] instances like `ChatGenerationProgressPersister` builds its session. */
class TurnSessionFactory
    @Inject
    constructor(
        private val chatPort: ChatPort,
        private val snapshotPort: ActiveChatTurnSnapshotPort,
        private val clock: Clock,
    ) {
        fun start(
            mode: Mode,
            key: ActiveChatTurnKey,
            userMessageId: MessageId,
            primaryModelType: ModelType,
            onDropped: (TurnPhaseTransition.Dropped) -> Unit = {},
        ): TurnSession =
            TurnSession(
                key = key,
                accumulatorManager =
                    ChatGenerationAccumulatorManager(
                        mode = mode,
                        chatId = key.chatId,
                        userMessageId = userMessageId,
                        defaultAssistantMessageId = key.assistantMessageId,
                        chatRepository = chatPort,
                        clock = clock,
                    ),
                chatPort = chatPort,
                snapshotPort = snapshotPort,
                primaryModelType = primaryModelType,
                onDropped = onDropped,
            )
}

/**
 * Single owner of one turn's phase, persistence, and snapshot publishes
 * (ENC-1194 slice B).
 *
 * One session owns one `ActiveChatTurnKey` turn and one phase per assistant
 * message (council turns hold one phase per message; there is no turn-level
 * completion predicate). The session is the only writer of [TurnPhase]
 * (via [TurnPhaseTransitions]), the only persister of assistant rows (one
 * `ChatPort.persistTurnMessages` call per terminal settle, carrying every
 * message settled by that settle), and the only snapshot publisher
 * (whole-value writes: every publish carries the full projection of all
 * messages, never a merge delta).
 *
 * Record vs projection: at [start] the accumulator ensures the PROCESSING
 * assistant row exists (council rows are created through the existing
 * `ChatPort.createAssistantMessage` path; the default-mode row is the
 * placeholder the driver already created). The published snapshot is a pure
 * projection of the active phases over the accumulated content.
 *
 * Guaranteed terminal: wrap driver work in [execute]. Whatever the driver
 * does — exception, cancellation, or a stream that ends with no terminal
 * event — [execute] settles every still-active message exactly once in a
 * `finally`-style settle under `NonCancellable`, then rethrows the
 * driver's failure unchanged. First-terminal-wins: a `Finish` whose
 * terminal persist fails settles as `CompleteButNotSaved` (outcome
 * [TurnOutcome.NotSaved]) as its single terminal event, never
 * Finish-then-NotSaved, and the terminal snapshot still publishes. A
 * failed or cancelled turn keeps its outcome when its persist fails
 * (legacy semantics preserved).
 *
 * Dropped events are observable, never silent: regressions and late events
 * are recorded in [droppedEventsSnapshot] and reported to `onDropped`.
 * Event mapping from [MessageGenerationState] consciously covers the known
 * producer quirks: the image path's upfront `Processing` then
 * `EngineLoading` drops the `EngineLoading` as a stage regression; a
 * tool-loop `GENERATING -> THINKING` drops the same way; and the
 * accumulator's empty-GENERATING `applyProcessing` reset to PROCESSING
 * does not move the phase back — the `AdvanceTo(PROCESSING)` drops and is
 * logged while the accumulator content state is left as-is.
 *
 * Drivers do not move onto this session in slice B; legacy finalizers stay
 * live until slice C. Tool-record finalization at the guaranteed-terminal
 * settle lands with ENC-1196 mechanics, not here.
 */
// ENC-943 (TooManyFunctions): Session contract: the method set is the surface drivers call.; grouping rejected: the contract surface cannot shrink without changing the driver API.
@Suppress("TooManyFunctions")
class TurnSession internal constructor(
    val key: ActiveChatTurnKey,
    private val accumulatorManager: ChatGenerationAccumulatorManager,
    private val chatPort: ChatPort,
    private val snapshotPort: ActiveChatTurnSnapshotPort,
    private val primaryModelType: ModelType,
    private val onDropped: (TurnPhaseTransition.Dropped) -> Unit = {},
) {
    private val mutex = Mutex()
    private val phasesByMessage = mutableMapOf<MessageId, TurnPhase>()
    private val dropped = mutableListOf<TurnPhaseTransition.Dropped>()

    /** Every dropped event, in order. Drops are the observable log of regressions and late events. */
    val droppedEventsSnapshot: List<TurnPhaseTransition.Dropped>
        get() = synchronized(dropped) { dropped.toList() }

    fun phaseFor(messageId: MessageId): TurnPhase? = synchronized(phasesByMessage) { phasesByMessage[messageId] }

    fun phasesSnapshot(): Map<MessageId, TurnPhase> = synchronized(phasesByMessage) { phasesByMessage.toMap() }

    /**
     * Ensures the primary assistant row exists at PROCESSING and publishes the
     * first Active snapshot. Phases start at [TurnStage.LOADING]; drivers then
     * advance them through [applyGenerationState] or [offer].
     */
    suspend fun start() {
        mutex.withLock {
            accumulatorManager.reduce(MessageGenerationState.Processing(primaryModelType))
            accumulatorManager.toMessagesState().messages.keys.forEach { messageId ->
                phasesByMessage.putIfAbsent(messageId, TurnPhase.Active(TurnStage.LOADING))
            }
            publishLocked()
        }
    }

    /** Applies one legacy generation state: accumulates content, then maps it to a phase event. */
    suspend fun applyGenerationState(state: MessageGenerationState) {
        mutex.withLock {
            val snapshot = accumulatorManager.reduce(state)
            val messageId =
                snapshot.messages.entries
                    .firstOrNull { (_, messageSnapshot) -> messageSnapshot.modelType == state.modelTypeOrNull }
                    ?.key
            if (messageId == null) {
                publishLocked()
                return@withLock
            }
            phasesByMessage.putIfAbsent(messageId, TurnPhase.Active(TurnStage.LOADING))
            val event = state.toPhaseEvent()
            if (event == null) {
                publishLocked()
            } else {
                offerLocked(messageId, event)
            }
        }
    }

    /** Offers one phase event for [messageId]. Terminal events settle and persist through this session. */
    suspend fun offer(
        messageId: MessageId,
        event: TurnPhaseEvent,
    ) {
        mutex.withLock { offerLocked(messageId, event) }
    }

    /** Settles every still-active message as cancelled. Other sessions are never touched. */
    suspend fun cancel() {
        mutex.withLock { settleActiveLocked(TurnPhaseEvent.Cancel) }
    }

    /**
     * Runs driver [block] and guarantees a terminal settle in a finally-style
     * step: cancellation settles `Cancelled`, any other throwable settles
     * `Failed` with the `ChatInferenceErrorClassifier` kind wrapped as
     * [TurnFailureKind.Classified], and a clean return with active messages
     * settles `Failed` with [TurnFailureKind.StreamEndedWithoutTerminal].
     * The driver's throwable is rethrown unchanged after the settle.
     */
    suspend fun execute(block: suspend TurnSession.() -> Unit) {
        try {
            block(this)
        } catch (error: CancellationException) {
            settleAfterDriverLocked(error)
            throw error
        } catch (error: Throwable) {
            settleAfterDriverLocked(error)
            throw error
        }
        settleAfterDriverLocked(error = null)
    }

    private suspend fun settleAfterDriverLocked(error: Throwable?) {
        withContext(NonCancellable) {
            mutex.withLock {
                when (error) {
                    is CancellationException -> settleActiveLocked(TurnPhaseEvent.Cancel)
                    is Throwable -> {
                        val failure = ChatInferenceErrorClassifier.classify(error)
                        settleActiveLocked(
                            TurnPhaseEvent.Fail(
                                failureKind = TurnFailureKind.Classified(failure.kind),
                                correlationId = failure.correlationId,
                            ),
                        )
                    }

                    null -> settleActiveLocked(
                        TurnPhaseEvent.Fail(TurnFailureKind.StreamEndedWithoutTerminal),
                    )
                }
            }
        }
    }

    private suspend fun offerLocked(
        messageId: MessageId,
        event: TurnPhaseEvent,
    ) {
        val current = phasesByMessage.getOrPut(messageId) { TurnPhase.Active(TurnStage.LOADING) }
        when (val transition = TurnPhaseTransitions.transition(current, event)) {
            is TurnPhaseTransition.Dropped -> recordDropLocked(transition)
            is TurnPhaseTransition.Applied ->
                when (transition.phase) {
                    is TurnPhase.Active -> {
                        phasesByMessage[messageId] = transition.phase
                        publishLocked()
                    }

                    is TurnPhase.Terminal -> settleTerminalLocked(mapOf(messageId to event))
                }
        }
    }

    private suspend fun settleActiveLocked(event: TurnPhaseEvent) {
        val activeIds = phasesByMessage.filterValues { phase -> phase is TurnPhase.Active }.keys
        if (activeIds.isEmpty()) return
        settleTerminalLocked(activeIds.associateWith { event })
    }

    /**
     * Settles [events] (one terminal event per message) as one terminal write:
     * every message settled here persists in a single `persistTurnMessages`
     * call, phases commit once, and one whole-value snapshot publishes. A
     * `Finish` whose persist fails (Exception or Error alike) commits
     * `CompleteButNotSaved` instead — the single terminal event offered for
     * that message is exchanged before any phase commits, so first-terminal
     * wins and `NotSaved` never follows a committed `Finished`.
     */
    private suspend fun settleTerminalLocked(events: Map<MessageId, TurnPhaseEvent>) {
        val candidateOutcomes = mutableMapOf<MessageId, TurnOutcome>()
        events.forEach { (messageId, event) ->
            val current = phasesByMessage.getOrPut(messageId) { TurnPhase.Active(TurnStage.LOADING) }
            when (val transition = TurnPhaseTransitions.transition(current, event)) {
                is TurnPhaseTransition.Dropped -> recordDropLocked(transition)
                is TurnPhaseTransition.Applied ->
                    (transition.phase as? TurnPhase.Terminal)?.let { candidateOutcomes[messageId] = it.outcome }
            }
        }
        if (candidateOutcomes.isEmpty()) return

        val payload =
            candidateOutcomes.keys.map { messageId ->
                projectMessageLocked(messageId, TurnPhase.Terminal(candidateOutcomes.getValue(messageId)))
            }
        // suspendRunCatching captures Exception and Error alike as failure and
        // rethrows CancellationException unchanged, per the cancellation contract.
        val persistError =
            suspendRunCatching {
                withContext(NonCancellable) { chatPort.persistTurnMessages(payload) }
            }.exceptionOrNull()

        candidateOutcomes.forEach { (messageId, outcome) ->
            val finalOutcome =
                when {
                    outcome is TurnOutcome.Finished && persistError != null -> TurnOutcome.NotSaved
                    else -> outcome
                }
            phasesByMessage[messageId] = TurnPhase.Terminal(finalOutcome)
        }
        publishLocked()
    }

    private fun recordDropLocked(droppedEvent: TurnPhaseTransition.Dropped) {
        synchronized(dropped) { dropped += droppedEvent }
        onDropped(droppedEvent)
    }

    private suspend fun publishLocked() {
        snapshotPort.publish(key, projectLocked())
    }

    /** Pure projection: accumulated content with each message's phase applied. No merging. */
    private fun projectLocked(): AccumulatedMessages {
        val accumulated = accumulatorManager.toMessagesState()
        return AccumulatedMessages(
            messages =
                accumulated.messages.mapValues { (messageId, snapshot) ->
                    projectMessageLocked(messageId, phasesByMessage[messageId], snapshot)
                },
        )
    }

    private fun projectMessageLocked(
        messageId: MessageId,
        phase: TurnPhase?,
        snapshot: MessageSnapshot? = null,
    ): MessageSnapshot {
        val base = snapshot ?: accumulatorManager.toMessagesState().messages.getValue(messageId)
        return when (phase) {
            is TurnPhase.Active ->
                base.copy(
                    messageState = phase.stage.toMessageState(),
                    isComplete = false,
                    completedButNotSaved = false,
                )

            is TurnPhase.Terminal -> projectTerminal(base, phase.outcome)
            null -> base
        }
    }

    private fun projectTerminal(
        snapshot: MessageSnapshot,
        outcome: TurnOutcome,
    ): MessageSnapshot {
        val failed = outcome as? TurnOutcome.Failed
        val classifiedKind = (failed?.failureKind as? TurnFailureKind.Classified)?.kind
        return snapshot.copy(
            messageState = MessageState.COMPLETE,
            isComplete = true,
            completedButNotSaved = outcome is TurnOutcome.NotSaved,
            failureKind = classifiedKind ?: snapshot.failureKind.takeIf { failed == null },
            failureErrorCategory =
                classifiedKind?.let { ChatInferenceErrorClassifier.categoryForKind(it) }
                    ?: snapshot.failureErrorCategory.takeIf { failed == null },
            failureCorrelationId = failed?.correlationId ?: snapshot.failureCorrelationId.takeIf { failed == null },
        )
    }
}

/** Every generation state carries its model type; council routing needs it per subtype. */
private val MessageGenerationState.modelTypeOrNull: ModelType
    get() =
        when (val state = this) {
            is MessageGenerationState.EngineLoading -> state.modelType
            is MessageGenerationState.Processing -> state.modelType
            is MessageGenerationState.ThinkingLive -> state.modelType
            is MessageGenerationState.GeneratingText -> state.modelType
            is MessageGenerationState.AnswerStreamBoundary -> state.modelType
            is MessageGenerationState.Finished -> state.modelType
            is MessageGenerationState.CompletedButNotSaved -> state.modelType
            is MessageGenerationState.Blocked -> state.modelType
            is MessageGenerationState.Failed -> state.modelType
            is MessageGenerationState.WebSearchSourcesAttached -> state.modelType
            is MessageGenerationState.ArtifactsAttached -> state.modelType
            is MessageGenerationState.MediaAttached -> state.modelType
            is MessageGenerationState.StepCompleted -> state.modelType
            is MessageGenerationState.TelemetryCaptured -> state.modelType
            is MessageGenerationState.ModelApiRetryScheduled -> state.modelType
        }

private fun TurnStage.toMessageState(): MessageState =
    when (this) {
        TurnStage.LOADING -> MessageState.ENGINE_LOADING
        TurnStage.PROCESSING -> MessageState.PROCESSING
        TurnStage.THINKING -> MessageState.THINKING
        TurnStage.GENERATING -> MessageState.GENERATING
    }

/**
 * Legacy generation state -> phase event. Non-phase states (stream boundary,
 * attached sources/artifacts/media, telemetry, retries, and non-final step
 * completions) map to null: they change accumulated content only and the
 * caller republishes the projection. `Blocked` maps to the classified
 * `TOOL_BLOCKED` failure the accumulator already records for it.
 */
private fun MessageGenerationState.toPhaseEvent(): TurnPhaseEvent? =
    when (val state = this) {
        is MessageGenerationState.EngineLoading -> TurnPhaseEvent.AdvanceTo(TurnStage.LOADING)
        is MessageGenerationState.Processing -> TurnPhaseEvent.AdvanceTo(TurnStage.PROCESSING)
        is MessageGenerationState.ThinkingLive -> TurnPhaseEvent.AdvanceTo(TurnStage.THINKING)
        is MessageGenerationState.GeneratingText -> TurnPhaseEvent.AdvanceTo(TurnStage.GENERATING)
        is MessageGenerationState.Finished -> TurnPhaseEvent.Finish
        is MessageGenerationState.Failed -> {
            val failure = ChatInferenceErrorClassifier.classify(state.error)
            TurnPhaseEvent.Fail(TurnFailureKind.Classified(failure.kind), failure.correlationId)
        }

        is MessageGenerationState.Blocked ->
            TurnPhaseEvent.Fail(TurnFailureKind.Classified(ChatInferenceFailureKind.TOOL_BLOCKED))

        is MessageGenerationState.CompletedButNotSaved -> TurnPhaseEvent.CompleteButNotSaved
        else -> null
    }



