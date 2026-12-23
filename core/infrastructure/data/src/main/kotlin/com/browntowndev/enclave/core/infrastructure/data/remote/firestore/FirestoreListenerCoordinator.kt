package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.TreeMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Owns the single live `users/{uid}/sync_events` listener. Entity collection listeners were
 * removed in favor of the server-sequenced event feed (FEAT-cloud-sync-event-feed).
 */
internal class FirestoreListenerCoordinator(
    private val ctx: FirestoreSyncContext,
    private val syncEventFeedClient: FirestoreSyncEventFeedClient,
    private val syncEventApplier: FirestoreSyncEventDispatcher,
    private val syncStateStore: FirestoreSyncStateStore,
    private val eventApplyMutex: Mutex = Mutex(),
    private val externalScope: CoroutineScope,
    private val cache: FirestoreSyncDocumentCache? = null,
    private val feedIntegrityRecovery: FirestoreSyncFeedIntegrityRecovery? = null,
) {
    private val listenerMutex = Mutex()
    private val pendingLiveEvents = TreeMap<Long, FirestoreSyncEvent>()
    private var eventListenerRegistration: FirestoreSyncEventListenerRegistration? = null
    private val listenerOperationSeq = AtomicLong(0)
    private var listenerDesiredAttached = false

    fun startListening() {
        val operation = listenerOperationSeq.incrementAndGet()
        listenerDesiredAttached = true
        externalScope.launch {
            applyListenerOperation(operation)
        }
    }

    fun stopListening() {
        val operation = listenerOperationSeq.incrementAndGet()
        listenerDesiredAttached = false
        externalScope.launch {
            applyListenerOperation(operation)
        }
    }

    suspend fun detachAllListeners() {
        listenerOperationSeq.incrementAndGet()
        listenerDesiredAttached = false
        listenerMutex.withLock {
            eventListenerRegistration?.remove()
            eventListenerRegistration = null
        }
        eventApplyMutex.withLock {
            pendingLiveEvents.clear()
        }
    }

    private suspend fun applyListenerOperation(operation: Long) {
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

    private suspend fun attachListenerIfNeeded() {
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

    private fun detachListenerIfCurrent() {
        eventListenerRegistration?.remove()
        eventListenerRegistration = null
    }

    private suspend fun applyLiveEvents(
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

    private suspend fun bufferFutureEvents(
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
    private suspend fun peekContiguousRun(startingSequence: Long): List<FirestoreSyncEvent> {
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
    private suspend fun walkContiguousRun(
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

    /** How a single step of [walkContiguousRun] ends: advance, or stop early. */
    private sealed interface ContiguousWalkStep {
        data class Continue(
            val nextSequence: Long,
        ) : ContiguousWalkStep

        data object Stop : ContiguousWalkStep
    }

    /** Why [walkContiguousRun] finished. */
    private enum class ContiguousWalkOutcome {
        /** [takeEvent] found no event for the next sequence (a gap). */
        ReachedGap,

        /** [ContiguousWalkStep.Stop] ended the walk early. */
        StoppedByAction,
    }

    private suspend fun handleDrainFailure(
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
        return ContiguousWalkStep.Stop
    }

    private suspend fun drainContiguousEvents(userId: String) {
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

    private fun pruneAppliedEvents(lastApplied: Long) {
        while (true) {
            val firstKey = pendingLiveEvents.firstKeyOrNull() ?: return
            if (firstKey > lastApplied) return
            pendingLiveEvents.remove(firstKey)
        }
    }

    private fun TreeMap<Long, FirestoreSyncEvent>.firstKeyOrNull(): Long? = if (isEmpty()) null else firstKey()
}
