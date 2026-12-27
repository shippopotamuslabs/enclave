package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.ExtractedUrlTrackerPort
import com.browntowndev.enclave.application.port.repository.MessagePersistenceMapper
import com.browntowndev.enclave.application.port.repository.MessagePort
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
import com.browntowndev.enclave.domain.model.chat.TurnPhaseDropReason
import com.browntowndev.enclave.domain.model.chat.TurnPhaseEvent
import com.browntowndev.enclave.domain.model.chat.TurnPhaseTransition
import com.browntowndev.enclave.domain.model.chat.TurnPhaseTransitions
import com.browntowndev.enclave.domain.model.chat.TurnStage
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.suspendRunCatching
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Builds [TurnSession] instances. */
class TurnSessionFactory
    @Inject
    constructor(
        private val chatPort: ChatPort,
        private val snapshotPort: ActiveChatTurnSnapshotPort,
        private val clock: Clock,
        private val embeddingEngine: EmbeddingEnginePort? = null,
        private val messagePort: MessagePort? = null,
        private val extractedUrlTracker: ExtractedUrlTrackerPort? = null,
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
                hooks =
                    TurnSessionHooks(
                        onDropped = onDropped,
                        persistParity =
                            TurnPersistParity(
                                chatPort = chatPort,
                                embeddingEngine = embeddingEngine,
                                messagePort = messagePort,
                                extractedUrlTracker = extractedUrlTracker,
                            ),
                    ),
            )
}

/**
 * Owns one turn: the phase of each assistant message, its terminal
 * persist, and its snapshot publishes.
 *
 * One session serves one [ActiveChatTurnKey]. Council turns hold one
 * phase per message; there is no turn-level completion predicate. Phases
 * change only through [TurnPhaseTransitions]. A terminal settle persists
 * every message it settles in one [ChatPort.persistTurnMessages] call and
 * then publishes one whole-value snapshot carrying all messages.
 *
 * [execute] guarantees a terminal settle: a driver exception settles
 * `Failed` with the classified kind, cancellation settles `Cancelled`,
 * and a clean return with active messages settles `Failed` with
 * [TurnFailureKind.StreamEndedWithoutTerminal]. The driver throwable is
 * rethrown unchanged; a settle failure is suppressed onto it.
 *
 * The first terminal event wins. A `Finish` whose persist fails settles
 * as `CompleteButNotSaved` (outcome [TurnOutcome.NotSaved]) instead, and
 * the terminal snapshot still publishes. A `CompleteButNotSaved` event
 * commits `NotSaved` without a persist attempt.
 *
 * Dropped events are observable, never silent: they are recorded in
 * [droppedEventsSnapshot] and reported to `onDropped`.
 */
// ENC-943 (TooManyFunctions): Session contract: the method set is the surface drivers call.; grouping rejected: the contract surface cannot shrink without changing the driver API.
@Suppress("TooManyFunctions")
class TurnSession internal constructor(
    val key: ActiveChatTurnKey,
    private val accumulatorManager: ChatGenerationAccumulatorManager,
    private val chatPort: ChatPort,
    private val snapshotPort: ActiveChatTurnSnapshotPort,
    private val primaryModelType: ModelType,
    private val hooks: TurnSessionHooks = TurnSessionHooks(),
) {
    private val mutex = Mutex()
    // Phases and drops use concurrent collections only: composite writes stay
    // under mutex, reads need no lock. One discipline for both maps/lists.
    private val phasesByMessage = ConcurrentHashMap<MessageId, TurnPhase>()
    private val projector = TurnMessageProjector(accumulatorManager, phasesByMessage)
    private val dropped = CopyOnWriteArrayList<TurnPhaseTransition.Dropped>()

    @Volatile private var fenced = false

    /** Every dropped event, in order. */
    val droppedEventsSnapshot: List<TurnPhaseTransition.Dropped>
        get() = dropped.toList()

    fun phaseFor(messageId: MessageId): TurnPhase? = phasesByMessage[messageId]

    fun phasesSnapshot(): Map<MessageId, TurnPhase> = phasesByMessage.toMap()

    /**
     * Fences this session: active phases settle as cancelled and later calls do nothing. Registry use only.
     *
     * This runs outside [mutex] so registration stays synchronous. An
     * in-flight settle must therefore recheck [fenced] under the mutex
     * immediately before it persists, commits phases, and publishes; a
     * fenced session never overwrites the fence outcome or publishes again.
     */
    internal fun fence() {
        fenced = true
        phasesByMessage.entries.forEach { (messageId, phase) ->
            if (phase is TurnPhase.Active) {
                phasesByMessage.replace(messageId, phase, TurnPhase.Terminal(TurnOutcome.Cancelled))
            }
        }
    }

    /**
     * Ensures the primary assistant row exists at PROCESSING and publishes the
     * first Active snapshot. Phases start at [TurnStage.LOADING]; drivers then
     * advance them through [applyGenerationState] or [offer].
     */
    suspend fun start() {
        mutex.withLock {
            if (fenced) return@withLock
            accumulatorManager.reduce(MessageGenerationState.Processing(primaryModelType))
            if (fenced) return@withLock
            accumulatorManager.toMessagesState().messages.keys.forEach { messageId ->
                phasesByMessage.putIfAbsent(messageId, TurnPhase.Active(TurnStage.LOADING))
            }
            publishLocked()
        }
    }

    /** Applies one legacy generation state: routes it, then accumulates content and maps it to a phase event. */
    suspend fun applyGenerationState(state: MessageGenerationState) {
        mutex.withLock {
            if (fenced) return@withLock
            val event = state.toPhaseEvent()
            val knownId = accumulatorManager.messageIdForModelType(state.modelType)
            if (dropIfTerminalLocked(knownId, event)) return@withLock
            val messageId = reduceStateLocked(state, event) ?: return@withLock
            phasesByMessage.putIfAbsent(messageId, TurnPhase.Active(TurnStage.LOADING))
            offerLocked(messageId, event)
        }
    }

    /** Syncs extracted flags, reduces [state], and persists sources early. Null means stop. */
    private suspend fun reduceStateLocked(
        state: MessageGenerationState,
        event: TurnPhaseEvent,
    ): MessageId? {
        syncExtractedSourcesLocked()
        accumulatorManager.reduce(state)
        if (fenced) return null
        hooks.persistParity?.persistSourcesEarly(state)
        if (fenced) return null
        val messageId = accumulatorManager.messageIdForModelType(state.modelType)
        if (messageId == null) {
            recordDropLocked(unroutableDrop(event))
            publishLocked()
            return null
        }
        return messageId
    }

    // Invariant: a terminal accumulator never changes again. Drop before reduce mutates it.
    // Every state maps to a real event (content-only states map to ContentUpdate),
    // so a late state after Terminal always records its drop; nothing is silent.
    private fun dropIfTerminalLocked(
        knownId: MessageId?,
        event: TurnPhaseEvent,
    ): Boolean {
        if (knownId == null) return false
        phasesByMessage.putIfAbsent(knownId, TurnPhase.Active(TurnStage.LOADING))
        val phase = phasesByMessage.getValue(knownId)
        if (phase !is TurnPhase.Terminal) return false
        recordDropLocked(TurnPhaseTransition.Dropped(phase, event, TurnPhaseDropReason.TERMINAL_PHASE))
        return true
    }

    private fun unroutableDrop(event: TurnPhaseEvent): TurnPhaseTransition.Dropped =
        TurnPhaseTransition.Dropped(
            phase = TurnPhase.Active(TurnStage.LOADING),
            event = event,
            reason = TurnPhaseDropReason.UNKNOWN_MESSAGE,
        )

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
     * Runs driver [block] and guarantees a terminal settle for messages
     * still active when it returns, fails, or is cancelled. The driver
     * throwable is rethrown unchanged; a settle failure never masks it and
     * is added to it as suppressed.
     */
    suspend fun execute(block: suspend TurnSession.() -> Unit) {
        val driverError = captureDriverError(block)
        if (driverError == null) {
            settleAfterDriverLocked(error = null)
            return
        }
        settleSuppressingOnto(driverError)
        throw driverError
    }

    // Cancellation is rethrown by the inner catch, then captured here so the settle still runs.
    private suspend fun captureDriverError(block: suspend TurnSession.() -> Unit): Throwable? =
        try {
            try {
                block(this)
                null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                error
            }
        } catch (error: CancellationException) {
            error
        }

    // The settle runs NonCancellable. A settle failure, CancellationException
    // included, is suppressed onto the driver error when it is not the driver
    // error itself; the driver error is then rethrown unchanged, never masked.
    private suspend fun settleSuppressingOnto(driverError: Throwable) {
        try {
            settleAfterDriverLocked(driverError)
        } catch (error: CancellationException) {
            if (error !== driverError) {
                driverError.addSuppressed(error)
            } else {
                throw error
            }
        } catch (settleError: Throwable) {
            if (settleError !== driverError) {
                driverError.addSuppressed(settleError)
            }
        }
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
        if (fenced) return
        // An id absent from the accumulator has no phase to store: compute the
        // transition from a transient starting phase and never persist an
        // entry for it, so no phantom Active phase survives the offer.
        val current = phasesByMessage[messageId] ?: TurnPhase.Active(TurnStage.LOADING)
        val known = accumulatorManager.toMessagesState().messages.containsKey(messageId)
        when (val transition = TurnPhaseTransitions.transition(current, event)) {
            is TurnPhaseTransition.Dropped -> recordDropLocked(transition)
            is TurnPhaseTransition.Applied ->
                when (transition.phase) {
                    is TurnPhase.Active ->
                        if (known) {
                            phasesByMessage[messageId] = transition.phase
                            publishLocked()
                        } else {
                            recordDropLocked(
                                TurnPhaseTransition.Dropped(current, event, TurnPhaseDropReason.UNKNOWN_MESSAGE),
                            )
                        }

                    is TurnPhase.Terminal -> settleTerminalLocked(mapOf(messageId to event))
                }
        }
    }

    private suspend fun settleActiveLocked(event: TurnPhaseEvent) {
        if (fenced) return
        val activeIds = phasesByMessage.filterValues { phase -> phase is TurnPhase.Active }.keys
        if (activeIds.isEmpty()) return
        settleTerminalLocked(activeIds.associateWith { event })
    }

    private fun syncExtractedSourcesLocked() {
        hooks.persistParity?.syncExtracted(accumulatorManager)
    }

    private suspend fun settleTerminalLocked(events: Map<MessageId, TurnPhaseEvent>) {
        if (fenced) return
        // Extracted flags land on the persisted snapshots even when extraction
        // happened after the accumulator snapshot was taken (legacy parity).
        syncExtractedSourcesLocked()
        val accumulated = accumulatorManager.toMessagesState().messages
        val candidateOutcomes = mutableMapOf<MessageId, TurnOutcome>()
        val candidateCurrents = mutableMapOf<MessageId, TurnPhase>()
        events.forEach { (messageId, event) ->
            val current = phasesByMessage[messageId] ?: TurnPhase.Active(TurnStage.LOADING)
            candidateOutcomeLocked(messageId, event, current, accumulated)?.let { outcome ->
                candidateOutcomes[messageId] = outcome
                candidateCurrents[messageId] = current
            }
        }
        if (candidateOutcomes.isEmpty()) return
        // Fence recheck before persist: after eviction this session must not
        // persist for its key. A fence landing during the persist suspend is
        // caught by the recheck before the phase commit below.
        if (fenced) return

        // CompleteButNotSaved candidates already carry NotSaved: commit them with no persist attempt.
        val persistIds = candidateOutcomes.filterValues { outcome -> outcome !is TurnOutcome.NotSaved }.keys
        val payload =
            persistIds.mapNotNull { messageId ->
                projector.projectMessage(
                    messageId,
                    TurnPhase.Terminal(candidateOutcomes.getValue(messageId)),
                    accumulated[messageId],
                )
            }
        val persistError =
            if (payload.isEmpty()) {
                null
            } else {
                suspendRunCatching {
                    withContext(NonCancellable) { chatPort.persistTurnMessages(payload) }
                }.exceptionOrNull()
            }

        // Fence recheck before phase commit: a fence that landed during the
        // persist suspend already settled these phases as cancelled, and this
        // settle must not overwrite them or publish after eviction.
        if (fenced) return
        commitOutcomesLocked(candidateOutcomes, candidateCurrents, persistError)
        publishLocked()
        // Post-persist parity runs after phases commit and the terminal
        // publish lands (see TurnPersistParity).
        if (persistError == null && payload.isNotEmpty() && !fenced) {
            hooks.persistParity?.run(payload)
        }
    }

    private fun commitOutcomesLocked(
        candidateOutcomes: Map<MessageId, TurnOutcome>,
        candidateCurrents: Map<MessageId, TurnPhase>,
        persistError: Throwable?,
    ) {
        candidateOutcomes.forEach { (messageId, outcome) ->
            val finalOutcome =
                when {
                    outcome is TurnOutcome.Finished && persistError != null -> TurnOutcome.NotSaved
                    else -> outcome
                }
            val terminal = TurnPhase.Terminal(finalOutcome)
            val current = candidateCurrents.getValue(messageId)
            if (phasesByMessage[messageId] == null) {
                phasesByMessage.putIfAbsent(messageId, terminal)
            } else {
                // Compare-and-set against the phase this outcome was computed
                // from, so a concurrent fence outcome is never overwritten.
                phasesByMessage.replace(messageId, current, terminal)
            }
        }
    }

    private fun candidateOutcomeLocked(
        messageId: MessageId,
        event: TurnPhaseEvent,
        current: TurnPhase,
        accumulated: Map<MessageId, MessageSnapshot>,
    ): TurnOutcome? =
        when (val transition = TurnPhaseTransitions.transition(current, event)) {
            is TurnPhaseTransition.Dropped -> {
                recordDropLocked(transition)
                null
            }

            is TurnPhaseTransition.Applied -> {
                val terminal = transition.phase as? TurnPhase.Terminal
                when {
                    terminal == null -> null
                    messageId in accumulated -> terminal.outcome
                    else -> {
                        // No accumulator backs this id: drop any phase entry
                        // for it so no phantom phase survives to be settled
                        // (and dropped) a second time by a later execute settle.
                        phasesByMessage.remove(messageId)
                        recordDropLocked(
                            TurnPhaseTransition.Dropped(current, event, TurnPhaseDropReason.UNKNOWN_MESSAGE),
                        )
                        null
                    }
                }
            }
        }

    private fun recordDropLocked(droppedEvent: TurnPhaseTransition.Dropped) {
        dropped += droppedEvent
        hooks.onDropped(droppedEvent)
    }

    private suspend fun publishLocked() {
        if (fenced) return
        snapshotPort.publish(key, projector.projectAll())
    }
}

/** Optional session hooks: drop reporting plus post-persist parity steps. */
internal class TurnSessionHooks(
    val onDropped: (TurnPhaseTransition.Dropped) -> Unit = {},
    val persistParity: TurnPersistParity? = null,
)

/** Projects accumulator snapshots through their turn phases for publish and persist. */
internal class TurnMessageProjector(
    private val accumulatorManager: ChatGenerationAccumulatorManager,
    private val phasesByMessage: ConcurrentHashMap<MessageId, TurnPhase>,
) {
    fun projectAll(): AccumulatedMessages {
        val accumulated = accumulatorManager.toMessagesState()
        return AccumulatedMessages(
            messages =
                accumulated.messages.mapValues { (messageId, snapshot) ->
                    projectMessage(messageId, phasesByMessage[messageId], snapshot) ?: snapshot
                },
        )
    }

    fun projectMessage(
        messageId: MessageId,
        phase: TurnPhase?,
        snapshot: MessageSnapshot? = null,
    ): MessageSnapshot? {
        val base = snapshot ?: accumulatorManager.toMessagesState().messages[messageId] ?: return null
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

/**
 * Post-persist parity with the legacy
 * `PersistAccumulatedChatMessagesUseCase`: extracted-flag sync before the
 * terminal write, early web-source persistence, per-message embeddings after
 * a successful persist, extracted-flag re-application now that source rows
 * exist, and the tracker clear. Ordinary failures degrade; an Error is
 * recorded, the remaining steps finish, then it rethrows. The session calls
 * [run] only after phases commit and the terminal publish lands, so a
 * deferred Error never blocks the settle outcome.
 */
internal class TurnPersistParity(
    private val chatPort: ChatPort,
    private val embeddingEngine: EmbeddingEnginePort?,
    private val messagePort: MessagePort?,
    private val extractedUrlTracker: ExtractedUrlTrackerPort?,
) {
    fun syncExtracted(accumulatorManager: ChatGenerationAccumulatorManager) {
        val urls = extractedUrlTracker?.urls.orEmpty()
        if (urls.isNotEmpty()) {
            accumulatorManager.markWebSearchSourcesExtracted(urls.toList())
        }
    }

    /** Sources persist as soon as they are known, without waiting for the terminal write. */
    suspend fun persistSourcesEarly(state: MessageGenerationState) {
        if (state is MessageGenerationState.WebSearchSourcesAttached && state.sources.isNotEmpty()) {
            chatPort.persistWebSearchSources(
                messageId = state.sources.first().messageId,
                sources = state.sources,
            )
        }
    }

    suspend fun run(payload: List<MessageSnapshot>) {
        val embedError = embedAll(payload)
        val flagError = reapplyExtractedFlags()
        val deferredError = embedError ?: flagError
        if (deferredError == null) {
            extractedUrlTracker?.clear()
        } else {
            throw deferredError
        }
    }

    private suspend fun embedAll(payload: List<MessageSnapshot>): Error? {
        val engine = embeddingEngine ?: return null
        val messages = messagePort ?: return null
        var deferredError: Error? = null
        payload.forEach { snapshot ->
            val error = embedOne(engine, messages, snapshot)
            if (error is Error && deferredError == null) {
                deferredError = error
            }
        }
        return deferredError
    }

    private suspend fun embedOne(
        engine: EmbeddingEnginePort,
        messages: MessagePort,
        snapshot: MessageSnapshot,
    ): Throwable? {
        val content = MessagePersistenceMapper.sanitizePersistedContent(snapshot.content)
        if (content.isBlank()) return null
        return suspendRunCatching {
            val embedding = engine.getEmbedding(content)
            messages.saveEmbedding(snapshot.messageId, embedding)
        }.exceptionOrNull()
    }

    private suspend fun reapplyExtractedFlags(): Error? {
        val urls = extractedUrlTracker?.urls.orEmpty()
        if (urls.isEmpty()) return null
        val error =
            suspendRunCatching {
                chatPort.markWebSearchSourcesExtracted(urls.toList())
            }.exceptionOrNull()
        return error as? Error
    }
}

private fun TurnStage.toMessageState(): MessageState =
    when (this) {
        TurnStage.LOADING -> MessageState.ENGINE_LOADING
        TurnStage.PROCESSING -> MessageState.PROCESSING
        TurnStage.THINKING -> MessageState.THINKING
        TurnStage.GENERATING -> MessageState.GENERATING
    }

/* Non-phase states map to ContentUpdate: content only, active phases absorb it and republish. */
private fun MessageGenerationState.toPhaseEvent(): TurnPhaseEvent =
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
        else -> TurnPhaseEvent.ContentUpdate
    }



