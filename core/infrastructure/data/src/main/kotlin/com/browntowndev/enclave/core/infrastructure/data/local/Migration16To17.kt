package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * ENC-1393 (schema v17): adds `server_content_hashes`, the Room-side sidecar
 * recording the server content hash last hydrated per sensitive field, so an
 * unchanged field can skip its server decrypt on later applies.
 */
internal object Migration16To17 {
    fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `server_content_hashes` (
                `collection_path` TEXT NOT NULL,
                `entity_id` TEXT NOT NULL,
                `field` TEXT NOT NULL,
                `content_hash_sha3_hex` TEXT NOT NULL,
                PRIMARY KEY(`collection_path`, `entity_id`, `field`)
            )
            """.trimIndent(),
        )
    }
}
