package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Owns the single live `users/{uid}/sync_events` listener. Entity collection listeners were
 * removed in favor of the server-sequenced event feed (FEAT-cloud-sync-event-feed).
 */
// ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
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
    private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase? = null,
    private val clock: Clock = SystemClock(),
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
            emitOperationOutcomeUseCase = emitOperationOutcomeUseCase,
            clock = clock,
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
