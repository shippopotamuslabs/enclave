package com.browntowndev.enclave.core.infrastructure.data.remote

import com.google.firebase.firestore.DocumentSnapshot

internal interface EntitySyncAdapter<RoomT> {
    val collectionPath: String

    /**
     * Atomically reserve any locally-pending writes for upload.
     *
     * Adapters whose pending state lives in a separate DataStore queue
     * (currently only the search-tool-settings queue) may capture the claim
     * result in a private field and surface it via [getClaimedForSync] —
     * the return value of this method is `Unit` to keep the existing
     * 20-adapter contract stable.
     */
    suspend fun claimPending()

    suspend fun getClaimedForSync(): List<RoomT>

    suspend fun markSynced(entities: List<RoomT>)

    suspend fun toFirestore(local: RoomT): Map<String, Any?>

    fun fromFirestore(doc: DocumentSnapshot): RoomT?

    /**
     * Merge one remote doc into the local store and report the typed outcome.
     * A doc the handler cannot write at all (e.g. its required parent row is
     * absent) returns [UpsertLocalOutcome.Skipped] instead of returning
     * silently or throwing, so callers count it as skipped — never applied.
     */
    suspend fun upsertLocal(
        entity: RoomT,
        doc: DocumentSnapshot,
        overwrite: Boolean = false,
    ): UpsertLocalOutcome

    suspend fun deleteLocal(id: String)

    fun getEntityId(entity: RoomT): String

    fun shouldDelete(entity: RoomT): Boolean = false

    suspend fun repairForSync(entity: RoomT): RoomT = entity
}

/**
 * Optional capability for adapters whose null [EntitySyncAdapter.fromFirestore]
 * result can represent an expected schema/lifecycle skip (for example a retired
 * utility type or unknown future model id) rather than an unexpected decode failure.
 * Callers report expected skips as warnings, never as exceptional Crashlytics failures.
 */
internal interface ExpectedSkipSyncAdapter {
    fun isExpectedSkip(doc: DocumentSnapshot): Boolean
}

/**
 * Typed outcome of decoding and locally applying a single remote document
 * (across both [EntitySyncAdapter.fromFirestore] in `RoomFirestoreSyncLocalStore`
 * and [EntitySyncAdapter.upsertLocal]), surfaced unchanged through the
 * local-store boundary so every caller counts a doc the same way: a
 * handler-level skip and a store-level skip are one counted outcome with one
 * log shape, never an applied upsert that silently wrote nothing.
 */
internal sealed interface UpsertLocalOutcome {
    /** The doc was reconciled locally: written, or the merge rules kept the existing local row. */
    data object Applied : UpsertLocalOutcome

    /** The doc was not written and cannot be written as-is; [reason] names why it was skipped. */
    data class Skipped(
        val reason: String,
    ) : UpsertLocalOutcome

    /** Decoding returned null unexpectedly; outer callers record one exceptional failure and skip. */
    data class DecodeFailed(
        val reason: String,
    ) : UpsertLocalOutcome
}
