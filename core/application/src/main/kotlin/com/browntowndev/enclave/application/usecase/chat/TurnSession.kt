package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.ExtractedUrlTrackerPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.port.repository.TurnSteerPort
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.SNAPSHOT_COALESCE_WINDOW_MS
import com.browntowndev.enclave.domain.model.chat.TurnFailureKind
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.chat.TurnPhaseDropReason
import com.browntowndev.enclave.domain.model.chat.TurnPhaseEvent
import com.browntowndev.enclave.domain.model.chat.TurnPhaseTransition
import com.browntowndev.enclave.domain.model.chat.TurnPhaseTransitions
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.chat.TurnStage
import com.browntowndev.enclave.domain.model.chat.isTerminalSnapshot
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlin.reflect.KClass
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
        private val embeddingEngine: EmbeddingEnginePort,
        private val messagePort: MessagePort,
        private val extractedUrlTracker: ExtractedUrlTrackerPort,
    ) {
        /** Tests keep the memory port. Hilt overwrites this with the Room store. */
        @set:Inject
        var steerPort: TurnSteerPort = MemoryTurnSteerPort()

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
                        publishCoalescer = TurnPublishCoalescer(clock),
                        onDropped = onDropped,
                        persistParity =
                            TurnPersistParity(
                                chatPort = chatPort,
                                embeddingEngine = embeddingEngine,
                                messagePort = messagePort,
                                extractedUrlTracker = extractedUrlTracker,
                            ),
                        steering =
                            TurnSteering(
                                steerPort = steerPort,
                                handoff = MessagePortSteerHandoffWriter(messagePort, clock),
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
// ENC-1432 (TooManyFunctions): session contract: the method set is the surface service and foreground drivers call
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
    private val publisher =
        TurnSnapshotPublisher(mutex, hooks.publishCoalescer, { fenced }, projector::projectAll) {
            snapshotPort.publish(key, it)
        }
    internal val steerView = TurnSessionSteerView(mutex, hooks.steering, phasesByMessage, projector) { fenced }

    /** Every dropped event, in order. */
    val droppedEventsSnapshot: List<TurnPhaseTransition.Dropped> get() = dropped.toList()

    fun phaseFor(messageId: MessageId): TurnPhase? = phasesByMessage[messageId]

    fun phasesSnapshot(): Map<MessageId, TurnPhase> = phasesByMessage.toMap()

    /**
     * The current whole-value snapshot, projected through live phases.
     * For the driving coroutine right after [applyGenerationState] returns:
     * the accumulator is stable because only the driver mutates it.
     */
    fun currentSnapshot(): AccumulatedMessages = projector.projectAll()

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
        publisher.cancelJobOnly()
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
            hooks.steering.adoptPending(key.assistantMessageId); publisher.publishLocked()
        }
    }

    /** Applies one legacy generation state: routes it, then accumulates content and maps it to a phase event. */
    suspend fun applyGenerationState(state: MessageGenerationState) {
        val parityPayload =
            mutex.withLock {
                if (fenced) return@withLock emptyList()
                val event = state.toPhaseEvent()
                val knownId = accumulatorManager.messageIdForModelType(state.modelType)
                if (dropIfTerminalLocked(knownId, event)) return@withLock emptyList<MessageSnapshot>()
                val messageId = reduceStateLocked(state, event) ?: return@withLock emptyList<MessageSnapshot>()
                phasesByMessage.putIfAbsent(messageId, TurnPhase.Active(TurnStage.LOADING))
                offerLocked(messageId, event)
            }
        runParityAfterLock(parityPayload)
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
            publisher.publishLocked()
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

    /** Offers one phase event for [messageId]. Terminal events settle and persist through this session. */
    suspend fun offer(
        messageId: MessageId,
        event: TurnPhaseEvent,
    ) {
        val parityPayload = mutex.withLock { offerLocked(messageId, event) }
        runParityAfterLock(parityPayload)
    }

    /** Settles every still-active message as cancelled. Other sessions are never touched. */
    suspend fun cancel() {
        val parityPayload = mutex.withLock { handoffAfter(settleActiveLocked(TurnPhaseEvent.Cancel)) }
        runParityAfterLock(parityPayload)
    }

    /**
     * Runs post-persist parity after the session mutex releases, so slow
     * embeddings never block other drivers. A deferred parity [Error] is
     * degraded here: the settle outcome already committed and published, so
     * it must never surface as a driver failure on a finished turn.
     */
    private suspend fun runParityAfterLock(payload: List<MessageSnapshot>) {
        if (payload.isEmpty() || fenced) return
        hooks.persistParity?.run(payload)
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
            publisher.captureError { block(this) }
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
            val parityPayload =
                mutex.withLock {
                    handoffAfter(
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
                    },
                    )
                }
            runParityAfterLock(parityPayload)
        }
    }

    private suspend fun offerLocked(
        messageId: MessageId,
        event: TurnPhaseEvent,
    ): List<MessageSnapshot> {
        if (fenced) return emptyList()
        // An id absent from the accumulator has no phase to store: compute the
        // transition from a transient starting phase and never persist an
        // entry for it, so no phantom Active phase survives the offer.
        val current = phasesByMessage[messageId] ?: TurnPhase.Active(TurnStage.LOADING)
        val known = accumulatorManager.toMessagesState().messages.containsKey(messageId)
        return when (val transition = TurnPhaseTransitions.transition(current, event)) {
            is TurnPhaseTransition.Dropped -> {
                recordDropLocked(transition)
                emptyList()
            }

            is TurnPhaseTransition.Applied ->
                when (transition.phase) {
                    is TurnPhase.Active ->
                        if (known) {
                            phasesByMessage[messageId] = transition.phase
                            publisher.publishLocked()
                            emptyList()
                        } else {
                            recordDropLocked(
                                TurnPhaseTransition.Dropped(current, event, TurnPhaseDropReason.UNKNOWN_MESSAGE),
                            )
                            emptyList()
                        }

                    is TurnPhase.Terminal -> settleTerminalLocked(mapOf(messageId to event))
                }
        }
    }

    private suspend fun settleActiveLocked(event: TurnPhaseEvent): List<MessageSnapshot> {
        if (fenced) return emptyList()
        val activeIds = phasesByMessage.filterValues { phase -> phase is TurnPhase.Active }.keys
        if (activeIds.isEmpty()) return emptyList()
        return settleTerminalLocked(activeIds.associateWith { event })
    }

    private fun syncExtractedSourcesLocked() {
        hooks.persistParity?.syncExtracted(accumulatorManager)
    }

    /**
     * Settles under the mutex: persist, phase commit, and terminal publish.
     * Returns the persisted payload for post-lock parity (empty when nothing
     * persisted); the caller runs parity after releasing the mutex.
     */
    private suspend fun settleTerminalLocked(events: Map<MessageId, TurnPhaseEvent>): List<MessageSnapshot> {
        if (fenced) return emptyList()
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
        if (candidateOutcomes.isEmpty()) return emptyList()
        // Fence recheck before persist: after eviction this session must not
        // persist for its key. A fence landing during the persist suspend is
        // caught by the recheck before the phase commit below.
        if (fenced) return emptyList()

        // Terminal snapshot production: stranded RUNNING tool calls finalize
        // here, keyed to the settled outcome, before any persist/publish
        // snapshot is built. Cancelled -> CANCELLED; every other terminal
        // outcome -> INTERRUPTED. Accumulators already finalized by a
        // completion handler (Finished/Failed/Blocked) have no RUNNING left.
        candidateOutcomes.forEach { (messageId, outcome) ->
            accumulatorManager.finalizeRunningToolCalls(
                messageId,
                if (outcome is TurnOutcome.Cancelled) ToolCallStatus.CANCELLED else ToolCallStatus.INTERRUPTED,
            )
        }
        val settledAccumulated = accumulatorManager.toMessagesState().messages

        // CompleteButNotSaved candidates already carry NotSaved: commit them with no persist attempt.
        val persistIds = candidateOutcomes.filterValues { outcome -> outcome !is TurnOutcome.NotSaved }.keys
        val payload =
            persistIds.mapNotNull { messageId ->
                projector.projectMessage(
                    messageId,
                    TurnPhase.Terminal(candidateOutcomes.getValue(messageId)),
                    settledAccumulated[messageId],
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
        if (fenced) return emptyList()
        commitOutcomesLocked(candidateOutcomes, candidateCurrents, persistError)
        publisher.publishLocked()
        // Post-persist parity runs after the mutex releases (see
        // runParityAfterLock); hand the committed payload to the caller.
        return if (persistError == null && payload.isNotEmpty() && !fenced) payload else emptyList()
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

}

private fun unroutableDrop(event: TurnPhaseEvent): TurnPhaseTransition.Dropped =
    TurnPhaseTransition.Dropped(
        phase = TurnPhase.Active(TurnStage.LOADING),
        event = event,
        reason = TurnPhaseDropReason.UNKNOWN_MESSAGE,
    )

private class TurnSnapshotPublisher(
    private val mutex: Mutex,
    private val coalescer: TurnPublishCoalescer,
    private val isFenced: () -> Boolean,
    private val projectSnapshot: () -> AccumulatedMessages,
    private val publishSnapshot: suspend (AccumulatedMessages) -> Unit,
) {
    @Volatile private var job: Job? = null
    private var activeScope: CoroutineScope? = null

    suspend fun publishLocked() {
        val snapshot = projectSnapshot()
        if (isFenced()) {
            cancel()
            return
        }
        if (coalescer.tryClaim(snapshot)) {
            cancel()
            publishSnapshot(snapshot)
        } else {
            schedule()
        }
    }

    suspend fun captureError(block: suspend () -> Unit): Throwable? =
        coroutineScope {
            activeScope = this
            try {
                block()
                null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                error
            } finally {
                activeScope = null
                cancel()
            }
        }

    fun schedule() {
        val scope = activeScope ?: return
        if (job?.isActive == true) return
        val delayMs = coalescer.remainingWindowMs()
        job =
            scope.launch {
                delay(delayMs)
                flushPending()
            }
    }

    fun cancelJobOnly() {
        job?.cancel()
        job = null
    }

    fun cancel() {
        cancelJobOnly()
        coalescer.clearPending()
    }

    private suspend fun flushPending() {
        val currentJob = currentCoroutineContext()[Job]
        mutex.withLock {
            if (job === currentJob) job = null
            if (isFenced()) return@withLock
            val snapshot = projectSnapshot()
            if (coalescer.claimTrailingFlush(snapshot)) {
                publishSnapshot(snapshot)
            }
        }
    }
}

/**
 * Structural shape of one message that streaming text alone cannot change.
 * Content and thinking text stay out so pure token growth still coalesces;
 * in-place visible changes (tool-call status, web-search extracted flags,
 * generated media, telemetry rows) stay in so they bypass the coalescing
 * window.
 */
private data class MessageStructuralSignature(
    val messageId: MessageId,
    val turnPhase: TurnPhase?,
    val segments: List<Pair<KClass<out MessageTranscriptSegment>, Int>>,
    val toolCalls: List<Pair<String, ToolCallStatus>>,
    val webSearchSources: List<Pair<String, Boolean>>,
    val generatedMediaUris: List<String>,
    val telemetryRowCount: Int,
)

/**
 * Structural signature of a snapshot: per-message turn phase, transcript
 * segment types/ordinals (list equality covers the count), flattened
 * tool-call (callId, status) pairs, web-search source (url, extracted)
 * pairs, generated media URIs, and the telemetry row count. Content and
 * thinking text stay out, so text growth changes none of these; a
 * tool-call row or status change, a media attach, a telemetry row, a
 * sources attach, an extracted-flag flip, or a stage advance changes at
 * least one.
 */
private fun AccumulatedMessages.structuralSignature(): List<MessageStructuralSignature> =
    messages.values.map { snapshot ->
        MessageStructuralSignature(
            messageId = snapshot.messageId,
            turnPhase = snapshot.turnPhase,
            segments = snapshot.transcriptSegments.map { segment -> segment::class to segment.ordinal },
            toolCalls =
                snapshot.transcriptSegments
                    .filterIsInstance<MessageTranscriptSegment.ToolCalls>()
                    .flatMap { segment -> segment.calls.map { call -> call.callId to call.status } },
            webSearchSources = snapshot.webSearchSources.map { source -> source.url to source.extracted },
            generatedMediaUris = snapshot.generatedMediaUris,
            telemetryRowCount = snapshot.telemetryRows.size,
        )
    }

/**
 * Owns the publish-coalescing window ([SNAPSHOT_COALESCE_WINDOW_MS]). Callers
 * hold the session mutex, so no synchronization is needed here; a claimed
 * slot is recorded before the publish runs, which only matters if that
 * publish throws (no retry follows).
 *
 * A publish proceeds immediately when any of these holds:
 * - the snapshot is terminal (domain `isTerminalSnapshot`);
 * - no publish has claimed a slot yet;
 * - the wall clock stepped backwards past the last claim (treated as
 *   elapsed, and the window restarts from the new time);
 * - the window has elapsed;
 * - the snapshot's structural signature differs from the last published
 *   one, so visible state (tool calls, media, telemetry, sources and their
 *   extracted flags, stage) never waits for the next generation event. Pure
 *   text growth inside the window defers to a trailing-edge flush;
 *   structural and terminal publishes cancel any pending flush and publish
 *   immediately.
 */
internal class TurnPublishCoalescer(
    private val clock: Clock,
) {
    private var lastPublishMs: Long? = null
    private var lastPublishedSignature: List<MessageStructuralSignature>? = null
    private var hasPendingDeferred: Boolean = false

    fun tryClaim(snapshot: AccumulatedMessages): Boolean {
        val nowMs = clock.currentTimeMillis()
        val signature = snapshot.structuralSignature()
        val lastMs = lastPublishMs
        val allowed =
            snapshot.isTerminalSnapshot() ||
                lastMs == null ||
                nowMs < lastMs ||
                nowMs - lastMs >= SNAPSHOT_COALESCE_WINDOW_MS ||
                signature != lastPublishedSignature
        if (allowed) {
            lastPublishMs = nowMs
            lastPublishedSignature = signature
            hasPendingDeferred = false
        } else {
            hasPendingDeferred = true
        }
        return allowed
    }

    fun remainingWindowMs(): Long {
        val lastMs = lastPublishMs ?: return 0L
        val elapsed = clock.currentTimeMillis() - lastMs
        return if (elapsed < 0L) 0L else (SNAPSHOT_COALESCE_WINDOW_MS - elapsed).coerceAtLeast(0L)
    }

    fun claimTrailingFlush(snapshot: AccumulatedMessages): Boolean {
        if (!hasPendingDeferred) return false
        lastPublishMs = clock.currentTimeMillis()
        lastPublishedSignature = snapshot.structuralSignature()
        hasPendingDeferred = false
        return true
    }

    fun clearPending() {
        hasPendingDeferred = false
    }
}

/* Non-phase states map to ContentUpdate: content only, active phases absorb it and republish. */
private fun MessageGenerationState.toPhaseEvent(): TurnPhaseEvent =
    when (val state = this) {
        is MessageGenerationState.EngineLoading -> TurnPhaseEvent.AdvanceTo(TurnStage.LOADING)
        is MessageGenerationState.Processing -> TurnPhaseEvent.AdvanceTo(TurnStage.PROCESSING)
        is MessageGenerationState.ThinkingLive -> TurnPhaseEvent.AdvanceTo(TurnStage.THINKING)
        is MessageGenerationState.GeneratingText -> TurnPhaseEvent.AdvanceTo(TurnStage.GENERATING)
        is MessageGenerationState.Finished -> TurnPhaseEvent.Finish
        // A completed council step is final for its own message: settle it
        // Finished while siblings stay Active. A trailing Finished for the
        // same message then drops observably as TERMINAL_PHASE.
        // Scope differs from domain `isPipelineTerminal`, which is FINAL-only
        // for bus consumers; this mapping is per-message terminal for every step.
        is MessageGenerationState.StepCompleted -> TurnPhaseEvent.Finish
        is MessageGenerationState.Failed -> {
            val failure = ChatInferenceErrorClassifier.classify(state.error)
            TurnPhaseEvent.Fail(TurnFailureKind.Classified(failure.kind), failure.correlationId)
        }

        is MessageGenerationState.Blocked ->
            TurnPhaseEvent.Fail(TurnFailureKind.Classified(ChatInferenceFailureKind.TOOL_BLOCKED))

        is MessageGenerationState.CompletedButNotSaved -> TurnPhaseEvent.CompleteButNotSaved
        else -> TurnPhaseEvent.ContentUpdate
    }



