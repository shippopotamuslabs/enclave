package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * ENC-1429 (schema v18): removes the on-device document engine's storage.
 * Drops `library_items.document_json` and `library_items.target_format`
 * (only the removed docgen export flow read or wrote them), deletes every
 * DOCGEN library row with the rest of that engine, and drops the
 * `artifact_block_embeddings` sqlite-vec virtual table (its creation site
 * is gone with the block-embedding search). Everything else on
 * `library_items` stays: the table is the shared Library table.
 *
 * Column drops follow the MIGRATION_11_12 pattern: SQLite < 3.35 has no
 * DROP COLUMN (the Robolectric test runtime bundles 3.32.2; production is
 * always the bundled 3.49), so the version check there rebuilds the table
 * via rename-aside under legacy_alter_table.
 */
internal object Migration17To18 {
    private const val MIN_SQLITE_MINOR_WITH_DROP_COLUMN: Int = 35

    fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DELETE FROM `library_items` WHERE `source_kind` = 'DOCGEN'")
        db.execSQL("DROP TABLE IF EXISTS `artifact_block_embeddings`")
        if (supportsDropColumn(db)) {
            db.execSQL("ALTER TABLE `library_items` DROP COLUMN `document_json`")
            db.execSQL("ALTER TABLE `library_items` DROP COLUMN `target_format`")
        } else {
            rebuildLibraryItems(db)
        }
    }

    private fun rebuildLibraryItems(db: SupportSQLiteDatabase) {
        db.execSQL("PRAGMA legacy_alter_table = ON")
        db.execSQL("ALTER TABLE `library_items` RENAME TO `library_items_old`")
        createRebuiltLibraryItemsTable(db)
        insertRebuiltLibraryItems(db)
        finishRebuiltLibraryItems(db)
    }

    private fun createRebuiltLibraryItemsTable(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `library_items` (
                `id` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `mime_type` TEXT NOT NULL,
                `size_bytes` INTEGER NOT NULL,
                `content_hash` TEXT,
                `segment` TEXT NOT NULL,
                `folder_id` TEXT,
                `pinned_in_library` INTEGER NOT NULL,
                `pinned_to_history` INTEGER NOT NULL,
                `created_at` INTEGER NOT NULL,
                `modified_at` INTEGER NOT NULL,
                `last_opened_at` INTEGER,
                `source_kind` TEXT NOT NULL,
                `chat_id` TEXT,
                `message_id` TEXT,
                `session_id` TEXT,
                `sync_status` TEXT NOT NULL,
                `local_uri` TEXT NOT NULL,
                `preview_uri` TEXT,
                `remote_url` TEXT,
                `remote_preview_url` TEXT,
                `staging_remote_url` TEXT,
                `is_interactive_html` INTEGER NOT NULL,
                `prompt` TEXT,
                `media_type` TEXT,
                `author` TEXT,
                `extracted_text` TEXT,
                `state_schema_json` TEXT,
                `schema_version` INTEGER,
                `schema_hash` TEXT,
                `pending_sync` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `deleted` INTEGER NOT NULL,
                PRIMARY KEY(`id`),
                FOREIGN KEY(`folder_id`) REFERENCES `library_folders`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
            )
            """.trimIndent(),
        )
    }

    private fun insertRebuiltLibraryItems(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            INSERT INTO `library_items` (
                `id`, `title`, `mime_type`, `size_bytes`, `content_hash`, `segment`,
                `folder_id`, `pinned_in_library`, `pinned_to_history`, `created_at`,
                `modified_at`, `last_opened_at`, `source_kind`, `chat_id`, `message_id`,
                `session_id`, `sync_status`, `local_uri`, `preview_uri`, `remote_url`,
                `remote_preview_url`, `staging_remote_url`, `is_interactive_html`,
                `prompt`, `media_type`, `author`, `extracted_text`, `state_schema_json`,
                `schema_version`, `schema_hash`, `pending_sync`, `updated_at`, `deleted`
            )
            SELECT
                `id`, `title`, `mime_type`, `size_bytes`, `content_hash`, `segment`,
                `folder_id`, `pinned_in_library`, `pinned_to_history`, `created_at`,
                `modified_at`, `last_opened_at`, `source_kind`, `chat_id`, `message_id`,
                `session_id`, `sync_status`, `local_uri`, `preview_uri`, `remote_url`,
                `remote_preview_url`, `staging_remote_url`, `is_interactive_html`,
                `prompt`, `media_type`, `author`, `extracted_text`, `state_schema_json`,
                `schema_version`, `schema_hash`, `pending_sync`, `updated_at`, `deleted`
            FROM `library_items_old`
            """.trimIndent(),
        )
    }

    private fun finishRebuiltLibraryItems(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TABLE `library_items_old`")
        db.execSQL("PRAGMA legacy_alter_table = OFF")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_items_folder_id` ON `library_items` (`folder_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_items_segment` ON `library_items` (`segment`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_items_message_id` ON `library_items` (`message_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_items_chat_id` ON `library_items` (`chat_id`)")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_library_items_session_id_content_hash` " +
                "ON `library_items` (`session_id`, `content_hash`)",
        )
    }

    private fun supportsDropColumn(db: SupportSQLiteDatabase): Boolean {
        val cursor = db.query("SELECT sqlite_version()")
        cursor.use {
            if (!it.moveToFirst()) return false
            val parts = it.getString(0).split(".").mapNotNull { part -> part.toIntOrNull() }
            val major = parts.getOrNull(0) ?: return false
            val minor = parts.getOrNull(1) ?: 0
            return major > 3 || (major == 3 && minor >= MIN_SQLITE_MINOR_WITH_DROP_COLUMN)
        }
    }
}
