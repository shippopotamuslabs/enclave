package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Dao
import androidx.room.Query

@Dao
interface LibraryItemSyncDao {
    @Query("UPDATE library_items SET pending_sync = 2 WHERE pending_sync = 1 AND segment = :segment AND source_kind = :sourceKind")
    suspend fun claimPendingBySegmentAndSource(
        segment: String,
        sourceKind: String,
    )

    @Query("SELECT * FROM library_items WHERE pending_sync = 2 AND segment = :segment AND source_kind = :sourceKind")
    suspend fun getClaimedForSyncBySegmentAndSource(
        segment: String,
        sourceKind: String,
    ): List<LibraryItemEntity>

    @Query("UPDATE library_items SET pending_sync = 0 WHERE id IN (:ids) AND pending_sync = 2")
    suspend fun markSynced(ids: List<String>)

    @Query(
        """
        SELECT * FROM library_items
        WHERE sync_status = :syncStatus
          AND segment = :segment
          AND source_kind = :sourceKind
          AND deleted = 0
        """,
    )
    suspend fun getBySyncStatus(
        syncStatus: String,
        segment: String,
        sourceKind: String,
    ): List<LibraryItemEntity>

    @Query(
        """
        SELECT * FROM library_items
        WHERE deleted = 1
          AND segment = :segment
          AND source_kind = :sourceKind
          AND sync_status != 'DELETED'
          AND sync_status != 'LOCAL_ONLY'
        """,
    )
    suspend fun getPendingDeletions(
        segment: String,
        sourceKind: String,
    ): List<LibraryItemEntity>

    @Query("UPDATE library_items SET sync_status = 'DELETED' WHERE id = :id")
    suspend fun markCloudDeleted(id: String)

    @Query("UPDATE library_items SET staging_remote_url = :url WHERE id = :id")
    suspend fun updateStagingUrl(
        id: String,
        url: String?,
    )

    @Query(
        """
        UPDATE library_items
        SET remote_url = :remoteUrl, staging_remote_url = NULL, sync_status = 'UPLOADED',
            pending_sync = 1, updated_at = :updatedAt
        WHERE id = :id
        """,
    )
    suspend fun markUploaded(
        id: String,
        remoteUrl: String,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE library_items SET sync_status = 'FAILED', updated_at = :updatedAt WHERE id = :id")
    suspend fun markUploadFailed(
        id: String,
        updatedAt: Long = System.currentTimeMillis(),
    )
}
