package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/** DAO for [ServerContentHashEntity] rows (ENC-1393). Entities only. */
@Dao
interface ServerContentHashDao {
    @Query(
        """
        SELECT content_hash_sha3_hex FROM server_content_hashes
        WHERE collection_path = :collectionPath AND entity_id = :entityId AND field = :field
        """,
    )
    suspend fun getHash(
        collectionPath: String,
        entityId: String,
        field: String,
    ): String?

    @Query(
        """
        SELECT * FROM server_content_hashes
        WHERE collection_path = :collectionPath AND entity_id = :entityId
        """,
    )
    suspend fun getHashes(
        collectionPath: String,
        entityId: String,
    ): List<ServerContentHashEntity>

    // REPLACE (not @Upsert): same behavior, and it also works on the
    // bundled-driver in-memory databases used by unit tests (ENC-460).
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ServerContentHashEntity)

    @Query(
        """
        DELETE FROM server_content_hashes
        WHERE collection_path = :collectionPath AND entity_id = :entityId AND field = :field
        """,
    )
    suspend fun deleteByTarget(
        collectionPath: String,
        entityId: String,
        field: String,
    ): Int

    @Query(
        """
        DELETE FROM server_content_hashes
        WHERE collection_path = :collectionPath AND entity_id = :entityId
        """,
    )
    suspend fun deleteByEntity(
        collectionPath: String,
        entityId: String,
    ): Int
}
