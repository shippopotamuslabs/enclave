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
            val contiguousEvents = mutableListOf<FirestoreSyncEvent>()
            walkContiguousRun(
                startingSequence = lastApplied + 1,
                consumeFromBuffer = false,
            ) { sequence, event ->
                contiguousEvents.add(event)
                sequence + 1
            }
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
     * Walks the contiguous run of [pendingLiveEvents] starting at [startingSequence],
     * handing each event to [action] in sequence order. The walk stops at the
     * first missing sequence (a gap), or when [action] returns null. [action]
     * returns the next sequence to visit, which lets the apply drain re-derive
     * it from the persisted cursor after each successful apply while the
     * prefetch walk simply advances by one. When [consumeFromBuffer] is set,
     * each event is removed from the buffer before [action] runs (the caller
     * re-buffers it on failure); otherwise events are only peeked at. Callers
     * must hold [eventApplyMutex].
     */
    private suspend fun walkContiguousRun(
        startingSequence: Long,
        consumeFromBuffer: Boolean,
        action: suspend (sequence: Long, event: FirestoreSyncEvent) -> Long?,
    ) {
        var sequence = startingSequence
        while (true) {
            val event =
                if (consumeFromBuffer) {
                    pendingLiveEvents.remove(sequence)
                } else {
                    pendingLiveEvents[sequence]
                } ?: break
            sequence = action(sequence, event) ?: break
        }
    }

    private suspend fun drainContiguousEvents(userId: String) {
        var lastApplied = syncStateStore.lastAppliedSequence(userId)
        pruneAppliedEvents(lastApplied)
        var stoppedEarly = false
        walkContiguousRun(
            startingSequence = lastApplied + 1,
            consumeFromBuffer = true,
        ) { nextSequence, event ->
            val outcome =
                suspendRunCatching {
                    syncEventApplier.apply(userId, event)
                }
            val failure = outcome.exceptionOrNull()
            if (failure != null) {
                val recovery = feedIntegrityRecovery
                if (failure is SyncFeedSequenceGapException && recovery != null) {
                    stoppedEarly = true
                    recovery.recoverFromSequenceGap(userId, failure.expectedSequence)
                    return@walkContiguousRun null
                }
                pendingLiveEvents[nextSequence] = event
                if (failure is SyncFeedSequenceGapException) throw failure
                if (failure is CancellationException) throw failure
                ctx.loggingPort.error(
                    FirestoreSyncContext.TAG,
                    "sync_events listener apply failed at sequence $nextSequence",
                    failure,
                )
                stoppedEarly = true
                return@walkContiguousRun null
            }
            val result = outcome.getOrThrow()
            if (result.lastAppliedSequence > lastApplied) {
                lastApplied = result.lastAppliedSequence
                syncStateStore.setLastAppliedSequence(userId, lastApplied)
                pruneAppliedEvents(lastApplied)
            }
            lastApplied + 1
        }
        if (stoppedEarly) return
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
