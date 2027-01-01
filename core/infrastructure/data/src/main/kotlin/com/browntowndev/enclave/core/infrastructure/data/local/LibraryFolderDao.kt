package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryFolderDao {
    @Query("SELECT * FROM library_folders WHERE (:segment IS NULL OR segment = :segment) AND deleted = 0 ORDER BY name ASC")
    fun observeFolders(segment: String? = null): Flow<List<LibraryFolderEntity>>

    @Query("SELECT * FROM library_folders WHERE id = :id AND deleted = 0")
    suspend fun getFolderById(id: String): LibraryFolderEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM library_folders WHERE id = :id)")
    suspend fun existsByIdIncludingDeleted(id: String): Boolean

    /**
     * Upserts a folder without triggering `ON DELETE SET NULL` on child `library_items.folder_id`
     * (unlike `OnConflictStrategy.REPLACE`, which deletes then inserts — ENC-634).
     */
    @Query(
        """
        INSERT INTO library_folders (id, name, segment, created_at, updated_at, pending_sync, deleted)
        VALUES (:id, :name, :segment, :createdAt, :updatedAt, :pendingSync, :deleted)
        ON CONFLICT(id) DO UPDATE SET
            name = excluded.name,
            segment = excluded.segment,
            updated_at = excluded.updated_at,
            pending_sync = excluded.pending_sync,
            deleted = excluded.deleted
        """,
    )
    // Room @Query upsert binds all table columns directly without introducing a wrapper type.
    // ENC-1433: Room @Query named parameters mirror the updated table columns; grouping them would not bind to the SQL placeholders.
    @Suppress("LongParameterList")
    suspend fun upsertFolder(
        id: String,
        name: String,
        segment: String,
        createdAt: Long,
        updatedAt: Long,
        pendingSync: Int,
        deleted: Boolean,
    )

    @Query(
        """
        UPDATE library_folders
        SET name = :name, pending_sync = 1, updated_at = :timestamp
        WHERE id = :id AND deleted = 0
        """,
    )
    suspend fun updateFolderName(
        id: String,
        name: String,
        timestamp: Long = System.currentTimeMillis(),
    ): Int

    @Query("UPDATE library_folders SET deleted = 1, pending_sync = 1, updated_at = :timestamp WHERE id = :id")
    suspend fun softDeleteById(
        id: String,
        timestamp: Long = System.currentTimeMillis(),
    )

    @Query("DELETE FROM library_folders WHERE id IN (:ids) AND deleted = 1")
    suspend fun purgeDeleted(ids: List<String>)

    @Query("UPDATE library_folders SET pending_sync = 2 WHERE pending_sync = 1")
    suspend fun claimPendingAll()

    @Query("SELECT * FROM library_folders WHERE pending_sync = 2")
    suspend fun getClaimedForSyncAll(): List<LibraryFolderEntity>

    @Query("UPDATE library_folders SET pending_sync = 0 WHERE id IN (:ids) AND pending_sync = 2")
    suspend fun markSynced(ids: List<String>)
}
