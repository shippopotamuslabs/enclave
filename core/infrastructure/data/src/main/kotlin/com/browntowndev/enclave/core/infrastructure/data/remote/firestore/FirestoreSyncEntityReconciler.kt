package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import android.database.sqlite.SQLiteConstraintException
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveBoundaryException
import com.browntowndev.enclave.core.infrastructure.data.telemetry.NoOpTelemetry
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await

// ENC-1433: distinct sync collaborators (ENC-1288); grouping them into FirestoreSyncContext would widen that context for one consumer.
@Suppress("LongParameterList")
internal open class FirestoreSyncEntityReconciler(
    private val firestoreProvider: () -> FirebaseFirestore,
    private val ctx: FirestoreSyncContext,
    private val adapterLookup: Map<String, EntitySyncAdapter<*>>,
    private val localStore: FirestoreSyncLocalStore,
    private val pendingSyncLookup: FirestoreSyncPendingSyncLookup,
    private val telemetry: Telemetry = NoOpTelemetry,
) {
    // ENC-1433: secondary constructor mirrors the primary constructor list with a FirebaseFirestore instance instead of a provider lambda.
    @Suppress("LongParameterList")
    constructor(
        firestore: FirebaseFirestore,
        ctx: FirestoreSyncContext,
        adapterLookup: Map<String, EntitySyncAdapter<*>>,
        localStore: FirestoreSyncLocalStore,
        pendingSyncLookup: FirestoreSyncPendingSyncLookup,
        telemetry: Telemetry = NoOpTelemetry,
    ) : this(
        firestoreProvider = { firestore },
        ctx = ctx,
        adapterLookup = adapterLookup,
        localStore = localStore,
        pendingSyncLookup = pendingSyncLookup,
        telemetry = telemetry,
    )

    private val firestore: FirebaseFirestore
        get() = firestoreProvider()

    data class ReconcileResult(
        val upsertsApplied: Int,
        val tombstonesApplied: Int,
        val upsertsSkipped: Int = 0,
    )

    open suspend fun reconcileFromCloudEntitySources(userId: String): ReconcileResult {
        var upsertsApplied = 0
        var upsertsSkipped = 0
        for (collectionPath in FirestoreSyncCollectionOrder.reconciliationOrder.filter { it in adapterLookup }) {
            val outcome = upsertCollection(userId, collectionPath)
            upsertsApplied += outcome.applied
            upsertsSkipped += outcome.skipped
        }
        val tombstonesApplied = tombstoneSweep(userId)
        DebugLog.w(
            FirestoreSyncContext.TAG,
            "Entity-source reconciliation for uid=$userId upserts=$upsertsApplied " +
                "skipped=$upsertsSkipped tombstones=$tombstonesApplied",
        )
        return ReconcileResult(
            upsertsApplied = upsertsApplied,
            tombstonesApplied = tombstonesApplied,
            upsertsSkipped = upsertsSkipped,
        )
    }

    private data class UpsertPassOutcome(
        val applied: Int,
        val skipped: Int,
    )

    private suspend fun upsertCollection(
        userId: String,
        collectionPath: String,
    ): UpsertPassOutcome {
        var applied = 0
        var skipped = 0
        paginateCollection(userId, collectionPath) { document ->
            val data = document.data ?: return@paginateCollection
            // One counted skip outcome, whichever layer reports it (ENC-928):
            // a handler that cannot write the doc returns a typed
            // UpsertLocalOutcome.Skipped, and per-document containment covers
            // the one expected poison-doc failure underneath it — a Room
            // foreign-key constraint violation (e.g. a model config whose
            // credentials parent is gone). Both are recorded as skipped in the
            // same log shape and reconciliation continues, so a single poison
            // doc cannot abort the remaining collections or the tombstone sweep
            // on every sync. A null handler decode returns either an expected
            // UpsertLocalOutcome.Skipped or an unexpected UpsertLocalOutcome.DecodeFailed
            // from RoomFirestoreSyncLocalStore; this boundary reports each once.
            // Every other failure — network re-fetch, repair write-back, missing source
            // document — is systemic or transient and must propagate, because the
            // recovery caller advances the feed cursor once reconciliation returns
            // normally.
            try {
                val outcome =
                    localStore.withTransaction {
                        localStore.upsert(
                            collectionPath = collectionPath,
                            entityId = document.id,
                            data = data,
                            eventDeviceId = document.getString("_sync_device_id"),
                        )
                    }
                when (outcome) {
                    UpsertLocalOutcome.Applied -> applied += 1
                    is UpsertLocalOutcome.Skipped,
                    is UpsertLocalOutcome.DecodeFailed,
                    -> {
                        skipped += 1
                        reportUpsertOutcome(
                            collectionPath = collectionPath,
                            entityId = document.id,
                            phase = "reconciliation",
                            outcome = outcome,
                            telemetry = telemetry,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SensitiveBoundaryException) {
                // Permanent hydration failure: one bounded outcome at this layer,
                // skip the doc, continue reconciliation. Transient failures
                // (UserContentException/IOException) are not this type and propagate.
                skipped += 1
                reportSensitiveBoundaryFailure(telemetry, e)
            } catch (e: SQLiteConstraintException) {
                skipped += 1
                DebugLog.w(
                    FirestoreSyncContext.TAG,
                    "Skipping $collectionPath doc ${document.id} during reconciliation: ${e.message}",
                    e,
                )
            }
        }
        return UpsertPassOutcome(applied = applied, skipped = skipped)
    }

    private suspend fun tombstoneSweep(userId: String): Int {
        var tombstones = 0
        for (collectionPath in FirestoreSyncCollectionOrder.reconciliationOrder.asReversed().filter { it in adapterLookup }) {
            val cloudIds = fetchCloudEntityIds(userId, collectionPath)
            val localIds = listLocalActiveEntityIds(collectionPath)
            val staleLocalIds =
                localIds.filter { localId ->
                    localId !in cloudIds && pendingSyncLookup.pendingSync(collectionPath, localId) == 0
                }
            for (localId in staleLocalIds) {
                // Same classified containment as the upsert pass (ENC-928): a
                // constraint violation on one tombstone is an expected skip;
                // anything else propagates.
                try {
                    localStore.withTransaction {
                        localStore.delete(collectionPath, localId)
                    }
                    tombstones += 1
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SQLiteConstraintException) {
                    DebugLog.w(
                        FirestoreSyncContext.TAG,
                        "Skipping tombstone delete of $collectionPath doc $localId: ${e.message}",
                        e,
                    )
                }
            }
        }
        return tombstones
    }

    private suspend fun fetchCloudEntityIds(
        userId: String,
        collectionPath: String,
    ): Set<String> {
        val ids = mutableSetOf<String>()
        paginateCollection(userId, collectionPath) { document ->
            ids += document.id
        }
        return ids
    }

    private suspend fun paginateCollection(
        userId: String,
        collectionPath: String,
        consumer: suspend (DocumentSnapshot) -> Unit,
    ) {
        var query: Query = firestore.collection("users/$userId/$collectionPath")
        var hasMore = true
        while (hasMore) {
            // Server-confirmed pages only (ENC-633): a cached/incomplete page must
            // never feed tombstone inference. Source.SERVER fails instead of
            // serving cache when offline; aborting here propagates out of
            // recovery without advancing the cursor.
            val snapshot = query.limit(PAGE_SIZE).get(Source.SERVER).await()
            check(!snapshot.metadata.isFromCache) {
                "Aborting reconciliation for $collectionPath: cached/partial page for uid=$userId"
            }
            snapshot.documents.filter { it.exists() }.forEach { document ->
                consumer(document)
            }
            hasMore = snapshot.size() >= PAGE_SIZE
            if (hasMore) {
                val lastDocument = snapshot.documents.last()
                query = query.startAfter(lastDocument)
            }
        }
    }

    private val localActiveIdProviders: Map<String, suspend () -> List<String>> =
        mapOf(
            "chats" to {
                ctx.daos.chatDao
                    .getAllChats()
                    .first()
                    .map { it.id.value }
            },
            "messages" to {
                ctx.daos.messageDao
                    .getAllMessages()
                    .first()
                    .map { it.message.id.value }
            },
            "memories" to { ctx.daos.memoriesDao.getAllIds() },
            "documents" to {
                ctx.daos.libraryItemDao.getAllActiveIdsBySegment("DOCUMENTS")
            },
            "api_credentials" to {
                ctx.daos.apiCredentialsDao
                    .getAll()
                    .map { it.id.value }
            },
            "local_models" to {
                ctx.daos.localModelsDao
                    .getAll()
                    .map { it.id.value }
            },
            "utility_models" to {
                ctx.daos.utilityModelsDao
                    .getAll()
                    .map { it.id.value }
            },
            "tts_providers" to {
                ctx.daos.ttsProviderDao
                    .getTtsProvidersSync()
                    .map { it.id }
            },
            "live_voice_providers" to {
                ctx.daos.liveVoiceProviderDao
                    .getLiveVoiceProvidersSync()
                    .map { it.id }
            },
            "media_providers" to {
                ctx.daos.mediaProviderDao
                    .observeAllMediaProviders()
                    .first()
                    .map { it.id }
            },
            "studio_albums" to {
                ctx.daos.libraryFolderDao
                    .observeFolders(null)
                    .first()
                    .map { it.id }
            },
            "studio_gallery" to {
                ctx.daos.libraryItemDao.getAllActiveIdsBySegment("MEDIA")
            },
            "default_models" to {
                ctx.daos.defaultModelsDao
                    .getAll()
                    .map { it.modelType.name }
            },
        )

    private suspend fun listLocalActiveEntityIds(collectionPath: String): List<String> =
        localActiveIdProviders[collectionPath]?.invoke() ?: emptyList()

    private companion object {
        const val PAGE_SIZE = 200L
    }
}
