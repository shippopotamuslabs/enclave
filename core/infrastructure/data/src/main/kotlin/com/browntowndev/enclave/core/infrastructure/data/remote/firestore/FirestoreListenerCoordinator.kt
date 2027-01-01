package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Owns the single live `users/{uid}/sync_events` listener. Entity collection listeners were
 * removed in favor of the server-sequenced event feed (FEAT-cloud-sync-event-feed).
 */
// ENC-1433: internal delegate assembled by FirestoreDataSource from its own injected collaborators; grouping would hide that single wiring site.
@Suppress("LongParameterList")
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
    private val delegate =
        FirestoreListenerCoordinatorDelegate(
            ctx = ctx,
            syncEventFeedClient = syncEventFeedClient,
            syncEventApplier = syncEventApplier,
            syncStateStore = syncStateStore,
            eventApplyMutex = eventApplyMutex,
            cache = cache,
            feedIntegrityRecovery = feedIntegrityRecovery,
        )

    fun startListening() {
        val operation = delegate.listenerOperationSeq.incrementAndGet()
        delegate.listenerDesiredAttached = true
        externalScope.launch {
            delegate.applyListenerOperation(operation)
        }
    }

    fun stopListening() {
        val operation = delegate.listenerOperationSeq.incrementAndGet()
        delegate.listenerDesiredAttached = false
        externalScope.launch {
            delegate.applyListenerOperation(operation)
        }
    }

    suspend fun detachAllListeners() {
        delegate.listenerOperationSeq.incrementAndGet()
        delegate.listenerDesiredAttached = false
        delegate.listenerMutex.withLock {
            delegate.eventListenerRegistration?.remove()
            delegate.eventListenerRegistration = null
        }
        eventApplyMutex.withLock {
            delegate.pendingLiveEvents.clear()
        }
    }
}
