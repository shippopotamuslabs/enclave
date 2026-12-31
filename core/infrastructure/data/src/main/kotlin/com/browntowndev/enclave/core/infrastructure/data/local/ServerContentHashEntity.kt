package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity

/**
 * Sidecar row recording the server content hash (`contentHashSha3Hex`) last
 * successfully hydrated into Room for one sensitive field (ENC-1393). On a
 * later v2 apply, a matching hash plus a locally decryptable Room value lets
 * hydration reuse the local plaintext instead of a server decrypt call.
 * [field] is the server field name (the camelCase Room field), matching the
 * server envelope store addressing.
 */
@Entity(
    tableName = "server_content_hashes",
    primaryKeys = ["collection_path", "entity_id", "field"],
)
data class ServerContentHashEntity(
    @ColumnInfo(name = "collection_path")
    val collectionPath: String,
    @ColumnInfo(name = "entity_id")
    val entityId: String,
    @ColumnInfo(name = "field")
    val field: String,
    @ColumnInfo(name = "content_hash_sha3_hex")
    val contentHashSha3Hex: String,
)
