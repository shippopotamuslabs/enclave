package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

// ENC-943 (TooManyFunctions, 11 functions): Room DAO contract: one method per query.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
@Dao
interface StudioAlbumDao {
    @Query("SELECT * FROM studio_albums WHERE deleted = 0 ORDER BY name ASC")
    fun observeAllAlbums(): Flow<List<StudioAlbumEntity>>

    // Creation only (fresh ids). Existing-row writes must use upsertAlbum: REPLACE
    // deletes the parent row first, firing ON DELETE SET NULL on
    // studio_gallery.albumId and silently dropping media membership (ENC-634).
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlbum(album: StudioAlbumEntity)

    @Query(
        """
        INSERT INTO studio_albums (id, name, pending_sync, updated_at, deleted)
        VALUES (:id, :name, :pendingSync, :updatedAt, :deleted)
        ON CONFLICT(id) DO UPDATE SET
            name = excluded.name,
            pending_sync = excluded.pending_sync,
            updated_at = excluded.updated_at,
            deleted = excluded.deleted
        """,
    )
    suspend fun upsertAlbum(
        id: String,
        name: String,
        pendingSync: Int,
        updatedAt: Long,
        deleted: Boolean,
    )

    @Query("UPDATE studio_albums SET name = :name, pending_sync = 1, updated_at = :timestamp WHERE id = :id")
    suspend fun updateAlbumName(
        id: String,
        name: String,
        timestamp: Long = System.currentTimeMillis(),
    )

    @Query("SELECT * FROM studio_albums WHERE id = :id AND deleted = 0")
    suspend fun getAlbumById(id: String): StudioAlbumEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM studio_albums WHERE id = :id)")
    suspend fun existsByIdIncludingDeleted(id: String): Boolean

    @Query("UPDATE studio_albums SET deleted = 1, pending_sync = 1, updated_at = :timestamp WHERE id = :id")
    suspend fun softDeleteById(
        id: String,
        timestamp: Long = System.currentTimeMillis(),
    )

    @Query("DELETE FROM studio_albums WHERE id IN (:ids) AND deleted = 1")
    suspend fun purgeDeleted(ids: List<String>)

    @Query("UPDATE studio_albums SET pending_sync = 2 WHERE pending_sync = 1")
    suspend fun claimPending()

    @Query("SELECT * FROM studio_albums WHERE pending_sync = 2")
    suspend fun getClaimedForSync(): List<StudioAlbumEntity>

    @Query("UPDATE studio_albums SET pending_sync = 0 WHERE id IN (:ids) AND pending_sync = 2")
    suspend fun markSynced(ids: List<String>)
}
