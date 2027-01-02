package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Explicit migrations that preserve user-created data. ENC-649 added the
 * missing 1->2 step so every prior schema version has a non-destructive
 * path to current and production can fail fast instead of wiping the
 * database when a migration is missing.
 */
object EnclaveDatabaseMigrations {
    // SQL below is verbatim from the exported v2 schema (2.json): the new
    // live_voice_providers table and default_models recreated with its
    // live_voice_provider_id column, foreign key, and indices. ALTER TABLE
    // ADD COLUMN cannot add the foreign key, so default_models is rebuilt.
    val MIGRATION_1_2 =
        object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `live_voice_providers` (`id` TEXT NOT NULL, " +
                        "`displayName` TEXT NOT NULL, `provider` TEXT NOT NULL, `voiceName` TEXT NOT NULL, " +
                        "`modelName` TEXT, `baseUrl` TEXT, `credentialAlias` TEXT NOT NULL, " +
                        "`pending_sync` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                        "`deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `default_models_new` (`model_type` TEXT NOT NULL, " +
                        "`local_config_id` TEXT, `api_config_id` TEXT, `tts_provider_id` TEXT, " +
                        "`media_provider_id` TEXT, `live_voice_provider_id` TEXT, " +
                        "`updated_at` INTEGER NOT NULL, `pending_sync` INTEGER NOT NULL, " +
                        "`deleted` INTEGER NOT NULL, PRIMARY KEY(`model_type`), " +
                        "FOREIGN KEY(`local_config_id`) REFERENCES `local_model_configurations`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                        "FOREIGN KEY(`api_config_id`) REFERENCES `api_model_configurations`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                        "FOREIGN KEY(`tts_provider_id`) REFERENCES `tts_providers`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                        "FOREIGN KEY(`media_provider_id`) REFERENCES `media_providers`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                        "FOREIGN KEY(`live_voice_provider_id`) REFERENCES `live_voice_providers`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE RESTRICT )",
                )
                db.execSQL(
                    "INSERT INTO `default_models_new` (`model_type`, `local_config_id`, `api_config_id`, " +
                        "`tts_provider_id`, `media_provider_id`, `live_voice_provider_id`, `updated_at`, " +
                        "`pending_sync`, `deleted`) " +
                        "SELECT `model_type`, `local_config_id`, `api_config_id`, `tts_provider_id`, " +
                        "`media_provider_id`, NULL, `updated_at`, `pending_sync`, `deleted` " +
                        "FROM `default_models`",
                )
                db.execSQL("DROP TABLE `default_models`")
                db.execSQL("ALTER TABLE `default_models_new` RENAME TO `default_models`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_default_models_local_config_id` " +
                        "ON `default_models` (`local_config_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_default_models_api_config_id` " +
                        "ON `default_models` (`api_config_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_default_models_tts_provider_id` " +
                        "ON `default_models` (`tts_provider_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_default_models_media_provider_id` " +
                        "ON `default_models` (`media_provider_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_default_models_live_voice_provider_id` " +
                        "ON `default_models` (`live_voice_provider_id`)",
                )
            }
        }

    val MIGRATION_2_3 =
        object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE local_model_configurations " +
                        "ADD COLUMN reasoning_budget INTEGER NOT NULL DEFAULT 1024",
                )
                db.execSQL(
                    "UPDATE local_model_configurations " +
                        "SET reasoning_budget = MAX(1, context_window / 4)",
                )
            }
        }

    val MIGRATION_3_4 =
        object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE api_model_configurations ADD COLUMN openrouter_preferred_provider TEXT",
                )
            }
        }

    val MIGRATION_4_5 =
        object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE api_model_configurations " +
                        "ADD COLUMN include_reasoning_content_on_request INTEGER NOT NULL DEFAULT 0",
                )
            }
        }
    val MIGRATION_5_6 =
        object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `cac_chat_bindings` (`chat_id` TEXT NOT NULL, " +
                        "`session_id` TEXT NOT NULL, `daemon_url` TEXT NOT NULL, " +
                        "`environment` TEXT NOT NULL, `project` TEXT NOT NULL, " +
                        "`status` TEXT NOT NULL, `created_at` INTEGER NOT NULL, " +
                        "`updated_at` INTEGER NOT NULL, `pending_stop` INTEGER NOT NULL, " +
                        "`stop_requested_at` INTEGER, PRIMARY KEY(`chat_id`))",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_cac_chat_bindings_pending_stop` " +
                        "ON `cac_chat_bindings` (`pending_stop`)",
                )
            }
        }

    val MIGRATION_6_7 =
        object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE cac_chat_bindings " +
                        "ADD COLUMN workdir TEXT NOT NULL DEFAULT ''",
                )
            }
        }

    // ENC-317 removed IMAGE_SAFETY_CLASSIFIER from UtilityType but left rows
    // written before the removal; reading one crashes ModelTypeConverters.
    val MIGRATION_7_8 =
        object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "DELETE FROM utility_models WHERE utility_type = 'image_safety_classifier'",
                )
            }
        }

    /**
     * ENC-949 (developer-authorized schema change): the local-image cleanup
     * removed FLUX2_VAE / QWEN3_TEXT_ENCODER from UtilityType, so rows written
     * before the removal would crash ModelTypeConverters when read. Data-only
     * migration (no DDL): delete the dead-type rows, keep everything else.
     * Mirrors MIGRATION_7_8 (ENC-317 cleanup, ENC-754 purge).
     */
    val MIGRATION_8_9 =
        object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "DELETE FROM utility_models WHERE utility_type IN ('flux2_vae', 'qwen3_text_encoder')",
                )
            }
        }

    // ENC-1152 (authorized schema v10): Provided assignments persist their
    // routing source + catalog model id on default_models. Existing rows get
    // NULLs, which the factory resolves exactly as legacy rows did before.
    val MIGRATION_9_10 =
        object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE default_models ADD COLUMN source TEXT")
                db.execSQL("ALTER TABLE default_models ADD COLUMN provided_model_id TEXT")
            }
        }

    // ENC-659 (slot collapse phase 1, schema v11): the live FAST assignment
    // becomes the DEFAULT slot unconditionally (FAST wins; MAIN is not
    // consulted). Data-only migration: rename the fast row in place,
    // preserving every config id column, and mark it pending_sync so the
    // DEFAULT document pushes on the next sync. Soft-deleted fast rows stay
    // as fast tombstones (B-1): renaming one would wipe the DEFAULT
    // assignment when the tombstone pushes. The THINKING row is NOT
    // deleted here: startup capture copies its config into that source's
    // enabled-models set, then deletes the row through the normal
    // soft-delete path so sync propagates the deletion.
    val MIGRATION_10_11 =
        object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "UPDATE default_models SET model_type = 'default', pending_sync = 1 " +
                        "WHERE model_type = 'fast' AND deleted = 0",
                )
            }
        }

    // ENC-557 (schema v12): retire the key-derived api_key_signature column
    // and its unique index. Credential identity is now the credential_alias
    // alone (which encodes the vault credential id for enrolled marker
    // rows); no component may derive identity from key material anymore.
    // Primary path (Chomp): drop the unique index, then DROP COLUMN — the
    // bundled Requery SQLite 3.49 supports it and no foreign-key definition
    // is touched, so api_model_configurations children cannot be disturbed.
    // SQLite < 3.35 has no DROP COLUMN (the Robolectric test runtime
    // bundles 3.32.2; production is always the bundled 3.49), so the
    // version check there rebuilds the table via rename-aside under
    // legacy_alter_table, which keeps child FK references naming
    // api_credentials. Either way every row is marked pending_sync so
    // already-synced credentials docs re-push once and shed the legacy
    // remote api_key_signature field via the delete sentinel in
    // ApiCredentialsSyncHandler.toFirestore.
    val MIGRATION_11_12 =
        object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX IF EXISTS `index_api_credentials_api_key_signature`")
                if (supportsDropColumn(db)) {
                    db.execSQL("ALTER TABLE `api_credentials` DROP COLUMN `api_key_signature`")
                } else {
                    db.execSQL("PRAGMA legacy_alter_table = ON")
                    db.execSQL("ALTER TABLE `api_credentials` RENAME TO `api_credentials_old`")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `api_credentials` (`id` TEXT NOT NULL, " +
                            "`display_name` TEXT NOT NULL, `provider` TEXT NOT NULL, `base_url` TEXT, " +
                            "`credential_alias` TEXT NOT NULL, `encrypted_api_key` BLOB, " +
                            "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                            "`pending_sync` INTEGER NOT NULL, `deleted` INTEGER NOT NULL, " +
                            "PRIMARY KEY(`id`))",
                    )
                    db.execSQL(
                        "INSERT INTO `api_credentials` (`id`, `display_name`, `provider`, `base_url`, " +
                            "`credential_alias`, `encrypted_api_key`, `created_at`, `updated_at`, " +
                            "`pending_sync`, `deleted`) " +
                            "SELECT `id`, `display_name`, `provider`, `base_url`, `credential_alias`, " +
                            "`encrypted_api_key`, `created_at`, `updated_at`, `pending_sync`, `deleted` " +
                            "FROM `api_credentials_old`",
                    )
                    db.execSQL("DROP TABLE `api_credentials_old`")
                    db.execSQL("PRAGMA legacy_alter_table = OFF")
                    db.execSQL(
                        "CREATE UNIQUE INDEX IF NOT EXISTS `index_api_credentials_credential_alias` " +
                            "ON `api_credentials` (`credential_alias`)",
                    )
                }
                db.execSQL("UPDATE `api_credentials` SET `pending_sync` = 1")
            }

        }

    // ENC-1194 slice G (developer-authorized schema v13): durable terminal
    // outcomes. message gains one nullable failure_kind column (stable
    // failure-kind code for FAILED rows); existing rows keep their state
    // and read failure_kind as NULL.
    val MIGRATION_12_13 =
        object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE message ADD COLUMN failure_kind TEXT")
            }
        }

    // ENC-1084 (developer-authorized schema v14): unified Library model.
    // Replaces studio_albums, studio_gallery, and documents with
    // library_folders and library_items, preserving all IDs so existing
    // chat references and AAD/blob bindings continue to resolve.
    val MIGRATION_13_14 =
        object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                Migration13To14.migrate(db)
            }
        }

    // ENC-1275 (schema v15): purge the retired FAST/THINKING slots.
    // default_models legacy rows (live or tombstone) are deleted outright;
    // message and message_vision_analysis rows keep their history and
    // read as the DEFAULT slot. Data-only migration (no DDL), mirroring
    // MIGRATION_8_9. Runs after MIGRATION_13_14 in the chain.
    val MIGRATION_14_15 =
        object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "DELETE FROM default_models WHERE model_type IN ('fast', 'thinking')",
                )
                db.execSQL(
                    "UPDATE message SET model_type = 'default' " +
                        "WHERE model_type IN ('fast', 'thinking')",
                )
                db.execSQL(
                    "UPDATE message_vision_analysis SET model_type = 'default' " +
                        "WHERE model_type IN ('fast', 'thinking')",
                )
            }
        }

    // ENC-1088 (schema v16): library_item_states for living HTML state.
    val MIGRATION_15_16 =
        object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                Migration15To16.migrate(db)
            }
        }

    // ENC-1393 (schema v17): server_content_hashes sidecar for hydrated
    // server content hashes; lets unchanged v2 fields skip server decrypt.
    val MIGRATION_16_17 =
        object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                Migration16To17.migrate(db)
            }
        }

    // ENC-1429 (schema v18): drop the docgen library columns, DOCGEN rows,
    // and the artifact block embeddings virtual table.
    val MIGRATION_17_18 =
        object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                Migration17To18.migrate(db)
            }
        }

    // ENC-1466 (schema v19): persist the daemon outbox placement on CAC chat
    // bindings so it survives provisioning poll re-reads like workdir does.
    val MIGRATION_18_19 =
        object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE cac_chat_bindings " +
                        "ADD COLUMN outbox_dir TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE cac_chat_bindings " +
                        "ADD COLUMN outbox_guidance TEXT NOT NULL DEFAULT ''",
                )
            }
        }

    // ENC-1474 (schema v20): message gains one nullable
    // failure_correlation_id column (support correlation reference for
    // FAILED rows, persisted alongside failure_kind); existing rows read
    // it as NULL.
    val MIGRATION_19_20 =
        object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE message ADD COLUMN failure_correlation_id TEXT")
            }
        }

    // ENC-1480 (schema v21): persist the living-document edit context on
    // CAC chat bindings (one stored home per binding, read by every
    // contract write); existing rows read the new columns as NULL, which
    // is the non-edit (brand-new document) shape.
    val MIGRATION_20_21 =
        object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cac_chat_bindings ADD COLUMN replaces_item_id TEXT")
                db.execSQL("ALTER TABLE cac_chat_bindings ADD COLUMN current_state_json TEXT")
                db.execSQL("ALTER TABLE cac_chat_bindings ADD COLUMN schema_json TEXT")
                db.execSQL("ALTER TABLE cac_chat_bindings ADD COLUMN living_document_title TEXT")
            }
        }

    val MIGRATION_21_22 =
        object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE api_credentials ADD COLUMN openai_api_mode TEXT")
            }
        }

    /** Canonical ordered migration chain; DataModule and certification tests both derive from this list. */
    val ALL_MIGRATIONS: List<Migration> =
        listOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10,
            MIGRATION_10_11,
            MIGRATION_11_12,
            MIGRATION_12_13,
            MIGRATION_13_14,
            MIGRATION_14_15,
            MIGRATION_15_16,
            MIGRATION_16_17,
            MIGRATION_17_18,
            MIGRATION_18_19,
            MIGRATION_19_20,
            MIGRATION_20_21,
            MIGRATION_21_22,
        )

    /** Current schema version, derived from the chain tail (never hand-maintained separately). */
    val CURRENT_VERSION: Int = ALL_MIGRATIONS.last().endVersion
}
