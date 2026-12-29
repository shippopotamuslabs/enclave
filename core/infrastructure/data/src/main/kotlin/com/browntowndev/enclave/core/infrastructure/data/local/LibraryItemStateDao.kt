package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/** DAO for [LibraryItemStateEntity] rows, including the sync claim cycle (ENC-1088). */
@Dao
interface LibraryItemStateDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertState(entity: LibraryItemStateEntity)

    @Query("SELECT * FROM library_item_states WHERE library_item_id = :itemId AND deleted = 0")
    suspend fun getStateByItemId(itemId: String): LibraryItemStateEntity?

    @Query("SELECT * FROM library_item_states WHERE library_item_id = :itemId")
    suspend fun getStateIncludingDeleted(itemId: String): LibraryItemStateEntity?

    @Query("UPDATE library_item_states SET sync_status = 'CLAIMED' WHERE pending_sync = 1")
    suspend fun claimPendingStates()

    @Query("SELECT * FROM library_item_states WHERE sync_status = 'CLAIMED'")
    suspend fun getClaimedStates(): List<LibraryItemStateEntity>

    @Query("UPDATE library_item_states SET pending_sync = 0, sync_status = 'SYNCED' WHERE library_item_id = :itemId")
    suspend fun markStateSynced(itemId: String)

    @Query("UPDATE library_item_states SET deleted = 1, pending_sync = 1, sync_status = 'LOCAL_ONLY' WHERE library_item_id IN (:itemIds)")
    suspend fun softDeleteStatesForItems(itemIds: List<String>)

    @Query("DELETE FROM library_item_states WHERE library_item_id IN (:itemIds)")
    suspend fun hardDeleteStatesForItems(itemIds: List<String>)
}
