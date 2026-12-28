package com.browntowndev.enclave.core.infrastructure.data.remote.firestore
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.sync.syncOperationErrorType
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerOperationTelemetry
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.TreeMap
import java.util.concurrent.atomic.AtomicLong

/** How a single step of [walkContiguousRun] ends: advance, or stop early. */
internal sealed interface ContiguousWalkStep {
    data class Continue(
        val nextSequence: Long,
    ) : ContiguousWalkStep

    data object Stop : ContiguousWalkStep
}

// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class FirestoreListenerCoordinatorDelegate(
    private val ctx: FirestoreSyncContext,
    private val syncEventFeedClient: FirestoreSyncEventFeedClient,
    private val syncEventApplier: FirestoreSyncEventDispatcher,
    private val syncStateStore: FirestoreSyncStateStore,
    private val eventApplyMutex: Mutex,
    private val cache: FirestoreSyncDocumentCache?,
    private val feedIntegrityRecovery: FirestoreSyncFeedIntegrityRecovery?,
    private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase? = null,
    private val clock: Clock = SystemClock(),
) {
    val listenerMutex = Mutex()

    val pendingLiveEvents = TreeMap<Long, FirestoreSyncEvent>()

    var eventListenerRegistration: FirestoreSyncEventListenerRegistration? = null

    val listenerOperationSeq = AtomicLong(0)

    var listenerDesiredAttached = false

    /** Why [walkContiguousRun] finished. */
    internal enum class ContiguousWalkOutcome {
        /** [takeEvent] found no event for the next sequence (a gap). */
        ReachedGap,

        /** [ContiguousWalkStep.Stop] ended the walk early. */
        StoppedByAction,
    }

    suspend fun applyListenerOperation(operation: Long) {
        try {
            listenerMutex.withLock {
                if (operation != listenerOperationSeq.get()) {
                    return@withLock
                }
                if (listenerDesiredAttached) {
                    attachListenerIfNeeded()
                } else {
                    detachListenerIfCurrent()
                }
            }
            if (!listenerDesiredAttached && operation == listenerOperationSeq.get()) {
                eventApplyMutex.withLock {
                    if (operation == listenerOperationSeq.get()) {
                        pendingLiveEvents.clear()
                    }
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Throwable) {
            ctx.loggingPort.error(
                FirestoreSyncContext.TAG,
                "applyListenerOperation: failed for attach=$listenerDesiredAttached",
                failure,
            )
        }
    }

    // Listener-layer error branches (ENC-1183): one EXPECTED outcome per
    // failure branch, carrying only the bounded error type and token.
    private suspend fun emitListenerFailure(
        failure: Throwable,
        boundedMessage: String,
    ) {
        val emitUseCase = emitOperationOutcomeUseCase ?: return
        WorkerOperationTelemetry.emitExpectedFailure(
            emitOperationOutcomeUseCase = emitUseCase,
            logger = ctx.loggingPort,
            tag = FirestoreSyncContext.TAG,
            operationName = OPERATION_SYNC_LISTENER,
            errorType = failure.syncOperationErrorType(),
            boundedMessage = boundedMessage,
            nowMs = clock.currentTimeMillis(),
        )
    }

    suspend fun attachListenerIfNeeded() {
        if (eventListenerRegistration != null) {
            ctx.loggingPort.debug(
                FirestoreSyncContext.TAG,
                "startListening: sync_events listener already attached",
            )
            return
        }
        if (!ctx.cryptoManager.hasCachedKey()) {
            ctx.loggingPort.debug(
                FirestoreSyncContext.TAG,
                "startListening: Vault is locked, skipping",
            )
            return
        }
        val userId = ctx.userIdProvider() ?: return
        ctx.loggingPort.debug(
            FirestoreSyncContext.TAG,
            "startListening: Attaching sync_events listener for UID: $userId",
        )
        ctx.cleanupOrphanedPlaceholderChats()
        val lastApplied = syncStateStore.lastAppliedSequence(userId)
        eventListenerRegistration =
            syncEventFeedClient.attachLiveListener(userId, lastApplied) { events ->
                applyLiveEvents(userId, events)
            }
    }

    fun detachListenerIfCurrent() {
        eventListenerRegistration?.remove()
        eventListenerRegistration = null
    }

    suspend fun applyLiveEvents(
        userId: String,
        events: List<FirestoreSyncEvent>,
    ) {
        eventApplyMutex.withLock {
            bufferFutureEvents(userId, events)

            val lastApplied = syncStateStore.lastAppliedSequence(userId)
            val contiguousEvents = peekContiguousRun(startingSequence = lastApplied + 1)
            if (contiguousEvents.isNotEmpty()) {
                cache?.prefetch(userId, contiguousEvents)
            }

            try {
                drainContiguousEvents(userId)
            } finally {
                cache?.clear()
            }
        }
    }

    suspend fun bufferFutureEvents(
        userId: String,
        events: List<FirestoreSyncEvent>,
    ) {
        val lastApplied = syncStateStore.lastAppliedSequence(userId)
        for (event in events) {
            if (event.sequence > lastApplied) {
                pendingLiveEvents[event.sequence] = event
            }
        }
    }

    /**
     * Peeks at the contiguous run of [pendingLiveEvents] starting at
     * [startingSequence] — without removing anything — in sequence order, up
     * to the first missing sequence (a gap). Callers must hold
     * [eventApplyMutex].
     */
    suspend fun peekContiguousRun(startingSequence: Long): List<FirestoreSyncEvent> {
        val contiguousEvents = mutableListOf<FirestoreSyncEvent>()
        walkContiguousRun(
            startingSequence = startingSequence,
            takeEvent = { sequence -> pendingLiveEvents[sequence] },
        ) { sequence, event ->
            contiguousEvents.add(event)
            ContiguousWalkStep.Continue(nextSequence = sequence + 1)
        }
        return contiguousEvents
    }

    /**
     * The single contiguous-sequence walk shared by [peekContiguousRun] and
     * the apply drain in [drainContiguousEvents]. Each visited event is
     * supplied by [takeEvent] (peeking at or consuming from
     * [pendingLiveEvents]) and handed to [action], which decides whether the
     * walk continues at a following sequence or stops early. The walk also
     * stops — without [action] running — when [takeEvent] finds no event for
     * the next sequence (a gap). Callers must hold [eventApplyMutex].
     */
    suspend fun walkContiguousRun(
        startingSequence: Long,
        takeEvent: (sequence: Long) -> FirestoreSyncEvent?,
        action: suspend (sequence: Long, event: FirestoreSyncEvent) -> ContiguousWalkStep,
    ): ContiguousWalkOutcome {
        var sequence = startingSequence
        var outcome = ContiguousWalkOutcome.ReachedGap
        var runEnded = false
        while (!runEnded) {
            val event = takeEvent(sequence)
            if (event == null) {
                runEnded = true
            } else {
                when (val step = action(sequence, event)) {
                    is ContiguousWalkStep.Continue -> sequence = step.nextSequence
                    ContiguousWalkStep.Stop -> {
                        outcome = ContiguousWalkOutcome.StoppedByAction
                        runEnded = true
                    }
                }
            }
        }
        return outcome
    }

    suspend fun handleDrainFailure(
        failure: Throwable,
        sequence: Long,
        event: FirestoreSyncEvent,
        userId: String,
    ): ContiguousWalkStep {
        val recovery = feedIntegrityRecovery
        if (failure is SyncFeedSequenceGapException && recovery != null) {
            recovery.recoverFromSequenceGap(userId, failure.expectedSequence)
            return ContiguousWalkStep.Stop
        }
        pendingLiveEvents[sequence] = event
        if (failure is SyncFeedSequenceGapException) throw failure
        if (failure is CancellationException) throw failure
        ctx.loggingPort.error(
            FirestoreSyncContext.TAG,
            "sync_events listener apply failed at sequence $sequence",
            failure,
        )
        val collection =
            if (event.collectionPath in FirestoreSyncCollectionOrder.reconciliationOrder) {
                event.collectionPath
            } else {
                "unknown"
            }
        emitListenerFailure(failure, "sync_events_apply_failed;collection=$collection")
        return ContiguousWalkStep.Stop
    }

    suspend fun drainContiguousEvents(userId: String) {
        var lastApplied = syncStateStore.lastAppliedSequence(userId)
        pruneAppliedEvents(lastApplied)
        val walkOutcome =
            walkContiguousRun(
                startingSequence = lastApplied + 1,
                takeEvent = { sequence -> pendingLiveEvents.remove(sequence) },
            ) { sequence, event ->
                val applyOutcome =
                    suspendRunCatching {
                        syncEventApplier.apply(userId, event)
                    }
                val failure = applyOutcome.exceptionOrNull()
                if (failure != null) {
                    return@walkContiguousRun handleDrainFailure(
                        failure = failure,
                        sequence = sequence,
                        event = event,
                        userId = userId,
                    )
                }
                val result = applyOutcome.getOrThrow()
                if (result.lastAppliedSequence > lastApplied) {
                    lastApplied = result.lastAppliedSequence
                    syncStateStore.setLastAppliedSequence(userId, lastApplied)
                    pruneAppliedEvents(lastApplied)
                }
                ContiguousWalkStep.Continue(nextSequence = lastApplied + 1)
            }
        if (walkOutcome == ContiguousWalkOutcome.StoppedByAction) return
        val nextPending = pendingLiveEvents.firstKeyOrNull()
        if (nextPending != null && nextPending > lastApplied + 1) {
            ctx.loggingPort.warning(
                FirestoreSyncContext.TAG,
                "sync_events listener waiting for sequence ${lastApplied + 1} before applying $nextPending",
            )
        }
    }

    fun pruneAppliedEvents(lastApplied: Long) {
        while (true) {
            val firstKey = pendingLiveEvents.firstKeyOrNull() ?: return
            if (firstKey > lastApplied) return
            pendingLiveEvents.remove(firstKey)
        }
    }
}

internal fun TreeMap<Long, FirestoreSyncEvent>.firstKeyOrNull(): Long? = if (isEmpty()) null else firstKey()
