package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.sqlite.db.SupportSQLiteDatabase

internal object Migration13To14 {
    fun migrate(db: SupportSQLiteDatabase) {
        createLibraryTables(db)
        migrateStudioAlbums(db)
        migrateStudioGallery(db)
        migrateDocuments(db)
        dropLegacyTables(db)
    }

    private fun createLibraryTables(db: SupportSQLiteDatabase) {
        createLibraryFoldersTable(db)
        createLibraryItemsTable(db)
    }

    private fun createLibraryFoldersTable(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `library_folders` (
                `id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `segment` TEXT NOT NULL,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `pending_sync` INTEGER NOT NULL,
                `deleted` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_folders_segment` ON `library_folders` (`segment`)")
    }

    private fun createLibraryItemsTable(db: SupportSQLiteDatabase) {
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
                `document_json` TEXT,
                `author` TEXT,
                `target_format` TEXT,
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
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_items_folder_id` ON `library_items` (`folder_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_items_segment` ON `library_items` (`segment`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_items_message_id` ON `library_items` (`message_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_items_chat_id` ON `library_items` (`chat_id`)")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_library_items_session_id_content_hash` " +
                "ON `library_items` (`session_id`, `content_hash`)",
        )
    }

    private fun migrateStudioAlbums(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            INSERT INTO `library_folders` (`id`, `name`, `segment`, `created_at`, `updated_at`, `pending_sync`, `deleted`)
            SELECT `id`, `name`, 'MEDIA', `updated_at`, `updated_at`, `pending_sync`, `deleted`
            FROM `studio_albums`
            """.trimIndent(),
        )
    }

    private fun migrateStudioGallery(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            INSERT INTO `library_items` (
                `id`, `title`, `mime_type`, `size_bytes`, `content_hash`, `segment`, `folder_id`,
                `pinned_in_library`, `pinned_to_history`, `created_at`, `modified_at`, `last_opened_at`,
                `source_kind`, `chat_id`, `message_id`, `session_id`, `sync_status`, `local_uri`,
                `preview_uri`, `remote_url`, `remote_preview_url`, `staging_remote_url`,
                `is_interactive_html`, `prompt`, `media_type`, `document_json`, `author`, `target_format`,
                `extracted_text`, `state_schema_json`, `schema_version`, `schema_hash`,
                `pending_sync`, `updated_at`, `deleted`
            )
            SELECT
                g.`id`, g.`prompt`,
                CASE UPPER(g.`mediaType`)
                    WHEN 'VIDEO' THEN 'video/mp4'
                    WHEN 'MUSIC' THEN 'audio/mpeg'
                    WHEN 'AUDIO' THEN 'audio/mpeg'
                    ELSE 'image/png'
                END,
                0, NULL, 'MEDIA',
                CASE
                    WHEN g.`albumId` IS NOT NULL AND EXISTS (
                        SELECT 1 FROM `library_folders` f WHERE f.`id` = g.`albumId`
                    ) THEN g.`albumId`
                    ELSE NULL
                END,
                0, 0, g.`createdAt`, g.`updated_at`, NULL,
                'STUDIO_MEDIA', NULL, NULL, NULL,
                g.`syncStatus`, g.`mediaUri`, NULL, g.`remoteUrl`, g.`remoteThumbnailUrl`, g.`staging_remote_url`,
                0, g.`prompt`, g.`mediaType`, NULL, NULL, NULL,
                NULL, NULL, NULL, NULL, g.`pending_sync`, g.`updated_at`, g.`deleted`
            FROM `studio_gallery` g
            """.trimIndent(),
        )
    }

    private fun migrateDocuments(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            INSERT INTO `library_items` (
                `id`, `title`, `mime_type`, `size_bytes`, `content_hash`, `segment`, `folder_id`,
                `pinned_in_library`, `pinned_to_history`, `created_at`, `modified_at`, `last_opened_at`,
                `source_kind`, `chat_id`, `message_id`, `session_id`, `sync_status`, `local_uri`,
                `preview_uri`, `remote_url`, `remote_preview_url`, `staging_remote_url`,
                `is_interactive_html`, `prompt`, `media_type`, `document_json`, `author`, `target_format`,
                `extracted_text`, `state_schema_json`, `schema_version`, `schema_hash`,
                `pending_sync`, `updated_at`, `deleted`
            )
            SELECT
                d.`id`, d.`title`,
                CASE d.`target_format`
                    WHEN 'PDF' THEN 'application/pdf'
                    WHEN 'MARKDOWN' THEN 'text/markdown'
                    WHEN 'PLAIN_TEXT' THEN 'text/plain'
                    WHEN 'WORD' THEN 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
                    WHEN 'EXCEL' THEN 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
                    WHEN 'POWERPOINT' THEN 'application/vnd.openxmlformats-officedocument.presentationml.presentation'
                    ELSE 'application/pdf'
                END,
                0, NULL, 'DOCUMENTS', NULL,
                0, 0, d.`created_at`, d.`updated_at`, NULL,
                'DOCGEN',
                (SELECT m.`chat_id` FROM `message` m WHERE m.`id` = d.`message_id`),
                d.`message_id`, NULL, 'LOCAL_ONLY', '',
                NULL, NULL, NULL, NULL,
                0, NULL, NULL, d.`json`, d.`author`, d.`target_format`,
                NULL, NULL, NULL, NULL, d.`pending_sync`, d.`updated_at`, d.`deleted`
            FROM `documents` d
            """.trimIndent(),
        )
    }

    private fun dropLegacyTables(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS `studio_gallery`")
        db.execSQL("DROP TABLE IF EXISTS `studio_albums`")
        db.execSQL("DROP TABLE IF EXISTS `documents`")
    }
}
