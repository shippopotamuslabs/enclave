package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import androidx.room.withTransaction
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.ExpectedSkipSyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreSensitiveFieldRepairer
import com.browntowndev.enclave.core.infrastructure.data.remote.isServerEnvelopeDoc
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncExpectedFailureEmitter
import com.browntowndev.enclave.core.infrastructure.data.sync.syncOperationErrorType
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

internal const val OPERATION_SYNC_LISTENER = "cloud.sync.listener"

/**
 * Production [FirestoreSyncEventQueryGateway] backed by Firestore. Builds the canonical
 * `users/{uid}/sync_events` query shape required by the spec
 * (`whereGreaterThan("sequence", lastAppliedSequence)`, `orderBy("sequence")`,
 * `limit(pageSize)`) and decodes documents through [FirestoreSyncEventCodec] so the rest
 * of the data layer never sees Firestore types.
 */
internal class FirestoreBackedSyncEventQueryGateway(
    private val firestoreProvider: () -> FirebaseFirestore,
    private val externalScope: CoroutineScope,
    private val emitter: SyncExpectedFailureEmitter,
) : FirestoreSyncEventQueryGateway {
    private val firestore: FirebaseFirestore
        get() = firestoreProvider()

    override suspend fun fetchEvents(queryShape: FirestoreSyncEventFeedClient.QueryShape): List<FirestoreSyncEvent> {
        val snapshot = buildQuery(queryShape).get().await()
        return snapshot.documents.map { doc ->
            val data =
                doc.data
                    ?: throw IllegalArgumentException("sync event missing document data for ${doc.id}")
            FirestoreSyncEventCodec.parse(data)
        }
    }

    override fun listen(
        queryShape: FirestoreSyncEventFeedClient.QueryShape,
        onEvents: suspend (List<FirestoreSyncEvent>) -> Unit,
    ): FirestoreSyncEventListenerRegistration {
        val registration =
            buildQuery(queryShape).addSnapshotListener { snapshot, error ->
                handleSnapshot(snapshot = snapshot, error = error, onEvents = onEvents)
            }
        return object : FirestoreSyncEventListenerRegistration {
            override fun remove() = registration.remove()
        }
    }

    private fun handleSnapshot(
        snapshot: com.google.firebase.firestore.QuerySnapshot?,
        error: com.google.firebase.firestore.FirebaseFirestoreException?,
        onEvents: suspend (List<FirestoreSyncEvent>) -> Unit,
    ) {
        if (error != null) {
            emitListenerError(error)
            return
        }
        if (snapshot == null) return
        val events = addedOrModifiedEvents(snapshot)
        if (events.isEmpty()) return
        launchEventDispatch(onEvents, events)
    }

    // Listener onError branch (ENC-1183): one EXPECTED outcome per error
    // callback, launched on the external scope (the callback itself is
    // non-suspend). A cancelled scope emits nothing.
    private fun emitListenerError(error: Throwable) {
        externalScope.launch {
            emitter.emitExpectedFailure(
                tag = FirestoreSyncContext.TAG,
                operationName = OPERATION_SYNC_LISTENER,
                errorType = error.syncOperationErrorType(),
                boundedMessage = "sync_events_listener_error;collection=sync_events",
            )
        }
    }

    private fun addedOrModifiedEvents(snapshot: com.google.firebase.firestore.QuerySnapshot): List<FirestoreSyncEvent> =
        snapshot.documentChanges
            .filter { change ->
                change.type == com.google.firebase.firestore.DocumentChange.Type.ADDED ||
                    change.type == com.google.firebase.firestore.DocumentChange.Type.MODIFIED
            }.map { change ->
                FirestoreSyncEventCodec.parse(change.document.data)
            }

    private fun launchEventDispatch(
        onEvents: suspend (List<FirestoreSyncEvent>) -> Unit,
        events: List<FirestoreSyncEvent>,
    ) {
        externalScope.launch {
            try {
                onEvents(events)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Throwable) {
                DebugLog.e(
                    FirestoreSyncContext.TAG,
                    "sync_events listener dispatch failed",
                    failure,
                )
                throw failure
            }
        }
    }

    private fun buildQuery(queryShape: FirestoreSyncEventFeedClient.QueryShape): Query {
        val lastApplied =
            queryShape.filter.substringAfter("sequence > ", "0").toLongOrNull() ?: 0L
        return firestore
            .collection(queryShape.collectionPath)
            .whereGreaterThan("sequence", lastApplied)
            .orderBy("sequence")
            .let { query ->
                if (queryShape.limit == FirestoreSyncEventFeedClient.UNBOUNDED_LIVE_LISTENER) {
                    query
                } else {
                    query.limit(queryShape.limit)
                }
            }
    }
}

/**
 * Production [FirestoreSyncSourceDocumentStore] backed by Firestore. Fetches the canonical
 * source document at `users/{uid}/{collectionPath}/{entityId}` so the applier can resolve
 * dependencies recursively without each handler reaching into Firestore directly.
 */
internal class FirestoreBackedSyncSourceDocumentStore(
    private val firestoreProvider: () -> FirebaseFirestore,
    private val cache: FirestoreSyncDocumentCache? = null,
) : FirestoreSyncSourceDocumentStore {
    constructor(
        firestore: FirebaseFirestore,
        cache: FirestoreSyncDocumentCache? = null,
    ) : this({ firestore }, cache)

    private val firestore: FirebaseFirestore
        get() = firestoreProvider()

    override suspend fun getDocument(path: String): Map<String, Any?>? {
        val cached = cache?.getCachedSnapshot(path)
        if (cached != null) {
            return cached.data
        }
        val fromCacheDoc = cache?.getDocument(path)
        if (fromCacheDoc != null) {
            return fromCacheDoc
        }
        val snapshot = firestore.document(path).get().await()
        if (!snapshot.exists()) return null
        return snapshot.data
    }
}

/**
 * Production [FirestoreSyncLocalStore] backed by Room. For each upsert, the store fetches
 * the canonical Firestore [DocumentSnapshot] (so adapter mappers can use the same
 * `DocumentSnapshot.getString/getLong/...` API they use under the snapshot-listener path),
 * runs [FirestoreSensitiveFieldRepairer.hydrateInbound], decodes via
 * [EntitySyncAdapter.fromFirestore], calls [EntitySyncAdapter.upsertLocal] inside a
 * Room transaction via [EnclaveDatabase.withTransaction], and enqueues
 * [EmbeddingRegenerationCoordinator] for message/document content changes — mirroring the
 * existing per-collection handler behavior.
 */
// ENC-943 (LongParameterList, 12 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class RoomFirestoreSyncLocalStore(
    private val database: EnclaveDatabase,
    private val firestoreProvider: () -> FirebaseFirestore,
    private val userIdProvider: () -> String?,
    private val adapterLookup: Map<String, EntitySyncAdapter<*>>,
    private val repairer: FirestoreSensitiveFieldRepairer,
    private val embeddingCoordinator: EmbeddingRegenerationCoordinator,
    private val syncStateStore: FirestoreSyncStateStore,
    private val pendingSyncLookup: FirestoreSyncPendingSyncLookup,
    private val cache: FirestoreSyncDocumentCache? = null,
    // Invoked after a studio_gallery row is applied so the cloud download worker can fetch +
    // decrypt the bytes for media that arrived as metadata-only (remote URL, no local file).
    private val mediaDownloadTrigger: () -> Unit = {},
) : FirestoreSyncLocalStore {
    // ENC-943 (LongParameterList, 12 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    constructor(
        database: EnclaveDatabase,
        firestore: FirebaseFirestore,
        userIdProvider: () -> String?,
        adapterLookup: Map<String, EntitySyncAdapter<*>>,
        repairer: FirestoreSensitiveFieldRepairer,
        embeddingCoordinator: EmbeddingRegenerationCoordinator,
        syncStateStore: FirestoreSyncStateStore,
        pendingSyncLookup: FirestoreSyncPendingSyncLookup,
        cache: FirestoreSyncDocumentCache? = null,
        mediaDownloadTrigger: () -> Unit = {},
    ) : this(
        database = database,
        firestoreProvider = { firestore },
        userIdProvider = userIdProvider,
        adapterLookup = adapterLookup,
        repairer = repairer,
        embeddingCoordinator = embeddingCoordinator,
        syncStateStore = syncStateStore,
        pendingSyncLookup = pendingSyncLookup,
        cache = cache,
        mediaDownloadTrigger = mediaDownloadTrigger,
    )

    private val firestore: FirebaseFirestore
        get() = firestoreProvider()

    override suspend fun upsert(
        collectionPath: String,
        entityId: String,
        data: Map<String, Any?>,
        eventDeviceId: String?,
    ): UpsertLocalOutcome {
        val adapter =
            adapterLookup[collectionPath]
                ?: throw IllegalStateException("missing adapter for $collectionPath")
        val userId = userIdProvider() ?: return UpsertLocalOutcome.Skipped("no signed-in user")
        val docRef = firestore.document("users/$userId/$collectionPath/$entityId")
        val path = "users/$userId/$collectionPath/$entityId"
        val snapshot = cache?.getCachedSnapshot(path) ?: docRef.get().await()
        if (!snapshot.exists()) {
            throw IllegalStateException(
                "source document missing at apply for $collectionPath/$entityId",
            )
        }
        val original = snapshot.data ?: data
        // ENC-1387: v2 docs hydrate via the server content boundary and decode
        // from the hydrated map in memory; legacy docs keep the write-back path.
        val serverEnvelopeDoc = isServerEnvelopeDoc(original)
        val repaired = repairer.hydrateInbound(collectionPath, entityId, original)
        val decodeSnapshot =
            if (serverEnvelopeDoc) {
                MapDocumentSnapshotFactory.create(firestore, path, repaired)
            } else if (repaired != original) {
                cache?.invalidate(path)
                suspendRunCatching {
                    docRef.set(repaired, SetOptions.merge()).await()
                }.onFailure { failure ->
                    DebugLog.e(
                        FirestoreSyncContext.TAG,
                        "Failed to write back repaired doc $collectionPath/$entityId",
                        failure,
                    )
                }.getOrThrow()
                docRef.get().await()
            } else {
                snapshot
            }
        if (!decodeSnapshot.exists()) {
            throw IllegalStateException(
                "source document missing at apply for $collectionPath/$entityId",
            )
        }
        val outcome =
            applyAdapterUpsert(
                adapter = adapter,
                snapshot = decodeSnapshot,
                collectionPath = collectionPath,
                entityId = entityId,
                eventDeviceId = eventDeviceId ?: decodeSnapshot.getString("_sync_device_id"),
            )
        // ENC-1393: record the hydrated doc hashes only after the upsert
        // actually landed. Both production callers wrap upsert in a Room
        // transaction, so the sidecar writes join that transaction; a caller
        // without one still records immediately after the successful upsert,
        // before this call returns. Recording never fails the apply.
        if (serverEnvelopeDoc && outcome is UpsertLocalOutcome.Applied) {
            repairer.recordHydratedContentHashes(collectionPath, entityId, original)
        }
        return outcome
    }

    override suspend fun delete(
        collectionPath: String,
        entityId: String,
    ) {
        val adapter =
            adapterLookup[collectionPath]
                ?: throw IllegalStateException("missing adapter for $collectionPath")
        adapter.deleteLocal(entityId)
        repairer.deleteContentHashes(collectionPath, entityId)
    }

    override suspend fun <T> withTransaction(block: suspend () -> T): T = database.withTransaction { block() }

    private suspend fun <RoomT> applyAdapterUpsert(
        adapter: EntitySyncAdapter<RoomT>,
        snapshot: DocumentSnapshot,
        collectionPath: String,
        entityId: String,
        eventDeviceId: String?,
    ): UpsertLocalOutcome {
        val localDeviceId = syncStateStore.deviceId()
        val pendingSync = pendingSyncLookup.pendingSync(collectionPath, entityId)
        val entity =
            adapter.fromFirestore(snapshot)
                ?: return if ((adapter as? ExpectedSkipSyncAdapter)?.isExpectedSkip(snapshot) == true) {
                    UpsertLocalOutcome.Skipped(
                        reason = "skipped $collectionPath/$entityId during decode",
                    )
                } else {
                    UpsertLocalOutcome.DecodeFailed(
                        reason = "failed to decode $collectionPath/$entityId from Firestore",
                    )
                }
        val overwrite =
            FirestoreSyncRemoteApplyPolicy.overwriteForSameDeviceEcho(
                pendingSync = pendingSync,
                eventDeviceId = eventDeviceId,
                localDeviceId = localDeviceId,
            )
        val outcome = adapter.upsertLocal(entity, snapshot, overwrite = overwrite)
        // Post-apply side effects only fire for a doc that actually landed; a
        // handler-skipped doc changed nothing locally, so there is nothing to
        // re-embed or download.
        if (outcome is UpsertLocalOutcome.Applied) {
            when (collectionPath) {
                "messages" -> embeddingCoordinator.enqueueMessage(entityId)
                "documents" -> mediaDownloadTrigger()
                "studio_gallery" -> mediaDownloadTrigger()
                else -> Unit
            }
        }
        return outcome
    }
}
