package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Dao
import androidx.room.Query

// ENC-943 (TooManyFunctions, 17 functions): Room sync DAO keeps unified and legacy-scoped SQL queries side by side.
@Suppress("TooManyFunctions")
@Dao
interface LibraryItemSyncDao {
    @Query("UPDATE library_items SET pending_sync = 2 WHERE pending_sync = 1 AND segment = :segment")
    suspend fun claimPendingBySegment(segment: String)

    @Query("SELECT * FROM library_items WHERE pending_sync = 2 AND segment = :segment")
    suspend fun getClaimedForSyncBySegment(segment: String): List<LibraryItemEntity>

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

    @Query("SELECT * FROM library_items WHERE sync_status = :syncStatus AND deleted = 0")
    suspend fun getAllBySyncStatus(syncStatus: String): List<LibraryItemEntity>

    @Query(
        """
        SELECT * FROM library_items
        WHERE sync_status = 'UPLOADED'
          AND deleted = 0
          AND preview_uri IS NOT NULL
          AND remote_preview_url IS NULL
        """,
    )
    suspend fun getUploadedWithPreviewMissingRemote(): List<LibraryItemEntity>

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
          AND sync_status != 'DELETED'
          AND sync_status != 'LOCAL_ONLY'
        """,
    )
    suspend fun getAllPendingDeletions(): List<LibraryItemEntity>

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
        SET remote_url = :remoteUrl,
            remote_preview_url = COALESCE(:remotePreviewUrl, remote_preview_url),
            staging_remote_url = NULL,
            sync_status = 'UPLOADED',
            pending_sync = 1,
            updated_at = :updatedAt
        WHERE id = :id
        """,
    )
    suspend fun markUploaded(
        id: String,
        remoteUrl: String,
        updatedAt: Long = System.currentTimeMillis(),
        remotePreviewUrl: String? = null,
    )

    @Query(
        """
        UPDATE library_items
        SET remote_preview_url = :remotePreviewUrl,
            pending_sync = 1,
            updated_at = :updatedAt
        WHERE id = :id
        """,
    )
    suspend fun markPreviewUploaded(
        id: String,
        remotePreviewUrl: String,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE library_items SET local_uri = :localUri WHERE id = :id")
    suspend fun updateLocalUri(
        id: String,
        localUri: String,
    )

    @Query("UPDATE library_items SET preview_uri = :previewUri WHERE id = :id")
    suspend fun updatePreviewUri(
        id: String,
        previewUri: String,
    )

    @Query("UPDATE library_items SET sync_status = 'FAILED', updated_at = :updatedAt WHERE id = :id")
    suspend fun markUploadFailed(
        id: String,
        updatedAt: Long = System.currentTimeMillis(),
    )
}
