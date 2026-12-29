package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * ENC-1088: adds `library_item_states`, the per-item interactive state record
 * for living HTML documents. State lives outside the HTML file so content
 * regeneration keeps it; `state_json` is field-encrypted at rest.
 */
internal object Migration15To16 {
    fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `library_item_states` (
                `library_item_id` TEXT NOT NULL,
                `state_json` TEXT,
                `updated_at` INTEGER NOT NULL,
                `pending_sync` INTEGER NOT NULL,
                `sync_status` TEXT NOT NULL,
                `deleted` INTEGER NOT NULL,
                PRIMARY KEY(`library_item_id`)
            )
            """.trimIndent(),
        )
    }
}
