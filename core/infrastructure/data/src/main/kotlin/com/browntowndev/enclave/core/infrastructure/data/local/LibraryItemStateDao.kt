package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/** DAO for [LibraryItemStateEntity] rows, including the sync claim cycle (ENC-1088). */
@Dao
interface LibraryItemStateDao {
    @Query("SELECT * FROM library_item_states WHERE library_item_id = :itemId AND deleted = 0")
    suspend fun getStateByItemId(itemId: String): LibraryItemStateEntity?

    @Query("SELECT * FROM library_item_states WHERE library_item_id = :itemId")
    suspend fun getStateIncludingDeleted(itemId: String): LibraryItemStateEntity?

    @Query("UPDATE library_item_states SET sync_status = 'CLAIMED' WHERE pending_sync = 1")
    suspend fun claimPendingStates()

    @Query("SELECT * FROM library_item_states WHERE sync_status = 'CLAIMED'")
    suspend fun getClaimedStates(): List<LibraryItemStateEntity>

    /**
     * Marks one claimed row synced only when the row still carries the claimed
     * timestamp; a concurrent newer save (LOCAL_ONLY) is never cleared.
     */
    @Query(
        "UPDATE library_item_states SET pending_sync = 0, sync_status = 'SYNCED' " +
            "WHERE library_item_id = :itemId AND sync_status = 'CLAIMED' AND updated_at = :claimedUpdatedAt",
    )
    suspend fun markStateSynced(
        itemId: String,
        claimedUpdatedAt: Long,
    )

    @Query(
        "UPDATE library_item_states SET deleted = 1, pending_sync = 1, sync_status = 'LOCAL_ONLY', updated_at = :timestamp " +
            "WHERE library_item_id IN (:itemIds)",
    )
    suspend fun softDeleteStatesForItems(
        itemIds: List<String>,
        timestamp: Long,
    )

    @Query(
        "UPDATE library_item_states SET state_json = :stateJson, updated_at = :updatedAt, " +
            "pending_sync = :pendingSync, " +
            "sync_status = CASE WHEN :pendingSync = 1 THEN 'LOCAL_ONLY' ELSE 'SYNCED' END, deleted = :deleted " +
            "WHERE library_item_id = :itemId AND :updatedAt >= updated_at",
    )
    suspend fun updateStateIfNewer(
        itemId: String,
        stateJson: String?,
        updatedAt: Long,
        deleted: Int,
        pendingSync: Int,
    ): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertStateIfAbsent(entity: LibraryItemStateEntity): Long

    /**
     * Last-write-wins write built from the two conditional primitives:
     * update when the incoming timestamp is greater than or equal to the
     * stored one, insert when absent, then retry the update once so a
     * concurrent insert of an older row never beats a newer write.
     * Returns true when this call wrote the row.
     */
    suspend fun upsertStateIfNewer(entity: LibraryItemStateEntity): Boolean {
        val updated =
            updateStateIfNewer(
                itemId = entity.itemId,
                stateJson = entity.stateJson,
                updatedAt = entity.updatedAt,
                deleted = entity.deleted,
                pendingSync = entity.pendingSync,
            )
        if (updated > 0) return true
        if (insertStateIfAbsent(entity) > 0) return true
        return updateStateIfNewer(
            itemId = entity.itemId,
            stateJson = entity.stateJson,
            updatedAt = entity.updatedAt,
            deleted = entity.deleted,
            pendingSync = entity.pendingSync,
        ) > 0
    }

    @Query("DELETE FROM library_item_states WHERE library_item_id IN (:itemIds)")
    suspend fun hardDeleteStatesForItems(itemIds: List<String>)
}
