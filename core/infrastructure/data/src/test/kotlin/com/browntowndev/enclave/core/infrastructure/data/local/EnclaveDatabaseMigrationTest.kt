package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Each case opens its own database (ENC-400). [MigrationTestHelper] and the
 * schema checks need a fresh database at a specific version. Clearing one
 * shared database would hide the migration under test.
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class EnclaveDatabaseMigrationTest {
    @Test
    fun `database exposes expected tables and omits legacy ones`() {
        val db =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    EnclaveDatabase::class.java,
                ).allowMainThreadQueries()
                .build()

        val sqliteDb = db.openHelper.writableDatabase

        fun hasTable(tableName: String): Boolean {
            val cursor =
                sqliteDb.query(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
                    arrayOf(tableName),
                )
            return cursor.use { it.count == 1 }
        }

        assertTrue(hasTable("local_models"))
        assertTrue(hasTable("local_model_configurations"))
        assertTrue(hasTable("api_credentials"))
        assertTrue(hasTable("api_model_configurations"))
        assertTrue(hasTable("default_models"))
        assertTrue(hasTable("chat_summary"))
        assertTrue(hasTable("message_transcript_segment"))
        assertFalse(hasTable("models"))
        assertFalse(hasTable("api_models"))

        val cursor = sqliteDb.query("SELECT COUNT(*) FROM local_models")
        cursor.moveToFirst()
        assertEquals(0, cursor.getInt(0))
        cursor.close()

        val credentialColumnNames = columnNames(sqliteDb, "api_credentials")
        assertFalse(credentialColumnNames.contains("api_key_signature"))

        val indexNames = indexNames(sqliteDb, "api_credentials")
        assertFalse(indexNames.contains("index_api_credentials_api_key_signature"))
        assertTrue(indexNames.contains("index_api_credentials_credential_alias"))

        val localModelColumnNames = columnNames(sqliteDb, "local_models")
        assertTrue(localModelColumnNames.contains("display_name"))

        val localConfigColumns = sqliteDb.query("PRAGMA table_info('local_model_configurations')")
        val localConfigColumnDefaults =
            buildMap {
                localConfigColumns.use {
                    while (it.moveToNext()) {
                        put(
                            it.getString(it.getColumnIndexOrThrow("name")),
                            it.getString(it.getColumnIndexOrThrow("dflt_value")),
                        )
                    }
                }
            }
        assertEquals("1024", localConfigColumnDefaults["reasoning_budget"])

        db.close()
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-SCHEMA-001")
    fun scnSchema001_freshVersion1DatabaseCreatesUtilityModelsTable() {
        val db =
            Room
                .databaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    EnclaveDatabase::class.java,
                    "utility_models_schema_v1.db",
                ).fallbackToDestructiveMigration(dropAllTables = true)
                .allowMainThreadQueries()
                .build()
        try {
            val sqliteDb = db.openHelper.writableDatabase
            val columns =
                buildList {
                    val cursor = sqliteDb.query("PRAGMA table_info(utility_models)")
                    cursor.use {
                        while (it.moveToNext()) {
                            add(it.getString(it.getColumnIndexOrThrow("name")))
                        }
                    }
                }
            assertTrue(columns.contains("utility_type"))
            assertTrue(columns.contains("sha256"))
            assertTrue(columns.contains("pending_sync"))
            assertTrue(columns.contains("deleted"))

            val indexCursor = sqliteDb.query("PRAGMA index_list('utility_models')")
            var uniqueUtilityType = false
            indexCursor.use {
                while (it.moveToNext()) {
                    val indexName = it.getString(it.getColumnIndexOrThrow("name"))
                    val unique = it.getInt(it.getColumnIndexOrThrow("unique")) == 1
                    if (indexName == "index_utility_models_utility_type" && unique) {
                        uniqueUtilityType = true
                    }
                }
            }
            assertTrue(uniqueUtilityType)
        } finally {
            db.close()
        }
    }

    @Test
    fun `api credentials schema does not keep identity uniqueness index`() {
        val db =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    EnclaveDatabase::class.java,
                ).allowMainThreadQueries()
                .build()
        try {
            val sqliteDb = db.openHelper.readableDatabase
            val cursor = sqliteDb.query("PRAGMA index_list('api_credentials')")
            val indexNames =
                buildList {
                    cursor.use {
                        while (it.moveToNext()) {
                            add(it.getString(it.getColumnIndexOrThrow("name")))
                        }
                    }
                }

            assertFalse(indexNames.contains("index_api_credentials_provider_model_id_base_url"))
        } finally {
            db.close()
        }
    }

    @Test
    fun `migration 5-6 adds pending_sync column to all syncable tables`() {
        val db =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    EnclaveDatabase::class.java,
                ).allowMainThreadQueries()
                .build()

        try {
            val sqliteDb = db.openHelper.readableDatabase
            val syncableTables =
                listOf(
                    "message_file",
                    "message_vision_analysis",
                    "library_items",
                    "library_folders",
                    "api_credentials",
                    "api_model_configurations",
                    "local_model_configurations",
                    "default_models",
                    "local_models",
                    "memories",
                    "web_search_source",
                    "message_transcript_segment",
                    "tts_providers",
                    "media_providers",
                )
            for (table in syncableTables) {
                val cursor = sqliteDb.query("PRAGMA table_info('$table')")
                val columnNames =
                    buildList {
                        cursor.use {
                            while (it.moveToNext()) {
                                add(it.getString(it.getColumnIndexOrThrow("name")))
                            }
                        }
                    }
                assertTrue(columnNames.contains("pending_sync"), "$table should have pending_sync column")
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `migration 5-6 pending_sync column defaults to 0`() {
        val db =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    EnclaveDatabase::class.java,
                ).allowMainThreadQueries()
                .build()

        try {
            val sqliteDb = db.openHelper.readableDatabase
            val cursor = sqliteDb.query("PRAGMA table_info('memories')")
            val pendingSyncDefault =
                buildMap {
                    cursor.use {
                        while (it.moveToNext()) {
                            val name = it.getString(it.getColumnIndexOrThrow("name"))
                            val dflt = it.getString(it.getColumnIndexOrThrow("dflt_value"))
                            put(name, dflt)
                        }
                    }
                }
            assertEquals("0", pendingSyncDefault["pending_sync"])
        } finally {
            db.close()
        }
    }

    @Test
    fun `web_search_source table has extracted column with default false`() {
        val db =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    EnclaveDatabase::class.java,
                ).allowMainThreadQueries()
                .build()

        try {
            val sqliteDb = db.openHelper.readableDatabase

            val cursor = sqliteDb.query("PRAGMA table_info('web_search_source')")
            val extractedColumn =
                buildMap {
                    cursor.use {
                        while (it.moveToNext()) {
                            val name = it.getString(it.getColumnIndexOrThrow("name"))
                            val defaultValue = it.getString(it.getColumnIndexOrThrow("dflt_value"))
                            put(name, defaultValue)
                        }
                    }
                }

            assertTrue(extractedColumn.containsKey("extracted"), "extracted column should exist")
            assertEquals("0", extractedColumn["extracted"], "extracted should default to 0 (false)")
        } finally {
            db.close()
        }
    }

    @Test
    fun `cac_chat_bindings table exists with expected columns and pending_stop index`() {
        val db =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    EnclaveDatabase::class.java,
                ).allowMainThreadQueries()
                .build()

        try {
            val sqliteDb = db.openHelper.readableDatabase
            val cursor = sqliteDb.query("PRAGMA table_info('cac_chat_bindings')")
            val columnNames =
                buildList {
                    cursor.use {
                        while (it.moveToNext()) {
                            add(it.getString(it.getColumnIndexOrThrow("name")))
                        }
                    }
                }
            assertEquals(
                listOf(
                    "chat_id",
                    "session_id",
                    "daemon_url",
                    "environment",
                    "project",
                    "status",
                    "created_at",
                    "updated_at",
                    "pending_stop",
                    "stop_requested_at",
                    "workdir",
                    "outbox_dir",
                    "outbox_guidance",
                    "replaces_item_id",
                    "current_state_json",
                    "schema_json",
                    "living_document_title",
                ),
                columnNames,
            )

            val indexCursor = sqliteDb.query("PRAGMA index_list('cac_chat_bindings')")
            val indexNames =
                buildList {
                    indexCursor.use {
                        while (it.moveToNext()) {
                            add(it.getString(it.getColumnIndexOrThrow("name")))
                        }
                    }
                }
            assertTrue(indexNames.contains("index_cac_chat_bindings_pending_stop"))
        } finally {
            db.close()
        }
    }

    @Test
    fun scnPersist001_committedInferencePromptTableStructure() {
        val db =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    EnclaveDatabase::class.java,
                ).allowMainThreadQueries()
                .build()

        try {
            val sqliteDb = db.openHelper.readableDatabase
            val cursor = sqliteDb.query("PRAGMA table_info('message_committed_inference_prompt')")
            val columns =
                buildMap {
                    cursor.use {
                        while (it.moveToNext()) {
                            val name = it.getString(it.getColumnIndexOrThrow("name"))
                            val type = it.getString(it.getColumnIndexOrThrow("type"))
                            put(name, type)
                        }
                    }
                }

            assertTrue(columns.containsKey("message_id"), "message_id column must exist")
            assertTrue(columns.containsKey("inference_content"), "inference_content column must exist")
            assertTrue(columns.containsKey("updated_at"), "updated_at column must exist")
        } finally {
            db.close()
        }
    }

    @Test
    @org.junit.jupiter.api.DisplayName("LV-DB-001")
    fun lvDb001_liveVoiceProvidersTableExists() {
        val db =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    EnclaveDatabase::class.java,
                ).allowMainThreadQueries()
                .build()

        try {
            val sqliteDb = db.openHelper.writableDatabase
            val cursor =
                sqliteDb.query(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
                    arrayOf("live_voice_providers"),
                )
            assertTrue(cursor.use { it.count == 1 })
        } finally {
            db.close()
        }
    }

    @Test
    @org.junit.jupiter.api.DisplayName("LV-DB-002")
    fun lvDb002_defaultModelsHasLiveVoiceProviderIdColumn() {
        val db =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    EnclaveDatabase::class.java,
                ).allowMainThreadQueries()
                .build()

        try {
            val sqliteDb = db.openHelper.writableDatabase
            val cursor = sqliteDb.query("PRAGMA table_info('default_models')")
            val columnNames =
                buildList {
                    cursor.use {
                        while (it.moveToNext()) {
                            add(it.getString(it.getColumnIndexOrThrow("name")))
                        }
                    }
                }
            assertTrue(columnNames.contains("live_voice_provider_id"))
        } finally {
            db.close()
        }
    }

    @Test
    @org.junit.jupiter.api.DisplayName("LV-DB-VERSION-001")
    fun lvDbVersion001_databaseVersionIsTwentyTwo() {
        val db =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    EnclaveDatabase::class.java,
                ).allowMainThreadQueries()
                .build()

        try {
            assertEquals(22, db.openHelper.writableDatabase.version)
        } finally {
            db.close()
        }
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-3-4-001")
    fun scnMigration3To4001_databaseMigration3To4SuccessfullyAddsColumn() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db",
                3,
                listOf(EnclaveDatabaseMigrations.MIGRATION_3_4),
                targetVersion = 4,
            )

        assertEquals(4, migratedDb.version)
        val cursor = migratedDb.query("PRAGMA table_info('api_model_configurations')")
        var columnExists = false
        var columnType = ""
        var defaultValue: String? = null
        cursor.use {
            while (it.moveToNext()) {
                val name = it.getString(it.getColumnIndexOrThrow("name"))
                if (name == "openrouter_preferred_provider") {
                    columnExists = true
                    columnType = it.getString(it.getColumnIndexOrThrow("type"))
                    defaultValue = it.getString(it.getColumnIndexOrThrow("dflt_value"))
                }
            }
        }
        assertTrue(columnExists)
        assertEquals("TEXT", columnType.uppercase())
        assertNull(defaultValue)
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-4-5-001")
    fun scnMigration4To5001_databaseMigration4To5SuccessfullyAddsColumn() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-4-5",
                4,
                listOf(EnclaveDatabaseMigrations.MIGRATION_4_5),
                targetVersion = 5,
            )

        assertEquals(5, migratedDb.version)
        val cursor = migratedDb.query("PRAGMA table_info('api_model_configurations')")
        var columnExists = false
        var columnType = ""
        var defaultValue: String? = null
        cursor.use {
            while (it.moveToNext()) {
                val name = it.getString(it.getColumnIndexOrThrow("name"))
                if (name == "include_reasoning_content_on_request") {
                    columnExists = true
                    columnType = it.getString(it.getColumnIndexOrThrow("type"))
                    defaultValue = it.getString(it.getColumnIndexOrThrow("dflt_value"))
                }
            }
        }
        assertTrue(columnExists)
        assertEquals("INTEGER", columnType.uppercase())
        assertEquals("0", defaultValue)
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-5-6-001")
    fun scnMigration5To6001_databaseMigration5To6AddsCacChatBindingsAndPreservesRows() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-5-6",
                5,
                listOf(EnclaveDatabaseMigrations.MIGRATION_5_6),
                targetVersion = 6,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO chat (id, name, created, last_modified, pinned, pending_sync, updated_at, deleted) " +
                            "VALUES ('chat-1', 'preserved', 1, 1, 0, 0, 1, 0)",
                    )
                },
            )

        assertEquals(6, migratedDb.version)

        val tableCursor =
            migratedDb.query(
                "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
                arrayOf("cac_chat_bindings"),
            )
        assertTrue(tableCursor.use { it.count == 1 })

        var chatName: String? = null
        val rowCursor = migratedDb.query("SELECT name FROM chat WHERE id='chat-1'")
        rowCursor.use {
            if (it.moveToFirst()) {
                chatName = it.getString(0)
            }
        }
        assertEquals("preserved", chatName)
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-6-7-001")
    fun scnMigration6To7001_databaseMigration6To7AddsWorkdirAndPreservesRows() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-6-7",
                6,
                listOf(EnclaveDatabaseMigrations.MIGRATION_6_7),
                targetVersion = 7,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO cac_chat_bindings (chat_id, session_id, daemon_url, environment, project, " +
                            "status, created_at, updated_at, pending_stop, stop_requested_at) " +
                            "VALUES ('chat-1', 'session-1', 'https://daemon.example.com/mcp', 'stratum', 'enclave', " +
                            "'RUNNING', 1, 1, 0, NULL)",
                    )
                },
            )

        assertEquals(7, migratedDb.version)

        var workdir: String? = null
        var sessionId: String? = null
        val cursor = migratedDb.query("SELECT session_id, workdir FROM cac_chat_bindings WHERE chat_id='chat-1'")
        cursor.use {
            if (it.moveToFirst()) {
                sessionId = it.getString(0)
                workdir = it.getString(1)
            }
        }
        assertEquals("session-1", sessionId)
        assertEquals("", workdir)
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-7-8-001")
    fun scnMigration7To8001_databaseMigration7To8DeletesImageSafetyClassifierRows() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-7-8",
                7,
                listOf(EnclaveDatabaseMigrations.MIGRATION_7_8),
                targetVersion = 8,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO utility_models (id, utility_type, model_file_format, " +
                            "huggingface_model_name, remote_filename, local_filename, sha256, " +
                            "size_in_bytes, updated_at, pending_sync, deleted) VALUES " +
                            "('classifier-1', 'image_safety_classifier', 'ONNX', '', " +
                            "'model_quantized.onnx', 'model_quantized.onnx', 'classifier-sha', 1, 1, 0, 0)",
                    )
                    db.execSQL(
                        "INSERT INTO utility_models (id, utility_type, model_file_format, " +
                            "huggingface_model_name, remote_filename, local_filename, sha256, " +
                            "size_in_bytes, updated_at, pending_sync, deleted) VALUES " +
                            "('whisper-1', 'whisper', 'BIN', 'ggerganov/whisper.cpp', " +
                            "'ggml-base.en.bin', 'ggml-base.en.bin', 'whisper-sha', 1, 1, 0, 0)",
                    )
                },
            )

        assertEquals(8, migratedDb.version)

        var classifierCount = -1
        val classifierCursor =
            migratedDb.query(
                "SELECT COUNT(*) FROM utility_models WHERE utility_type='image_safety_classifier'",
            )
        classifierCursor.use {
            if (it.moveToFirst()) {
                classifierCount = it.getInt(0)
            }
        }
        assertEquals(0, classifierCount)

        var whisperFile: String? = null
        val rowCursor =
            migratedDb.query("SELECT local_filename FROM utility_models WHERE utility_type='whisper'")
        rowCursor.use {
            if (it.moveToFirst()) {
                whisperFile = it.getString(0)
            }
        }
        assertEquals("ggml-base.en.bin", whisperFile)
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-8-9-001")
    fun scnMigration8To9001_databaseMigration8To9DeletesDeadUtilityRows() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-8-9",
                8,
                listOf(EnclaveDatabaseMigrations.MIGRATION_8_9),
                targetVersion = 9,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO utility_models (id, utility_type, model_file_format, " +
                            "huggingface_model_name, remote_filename, local_filename, sha256, " +
                            "size_in_bytes, updated_at, pending_sync, deleted) VALUES " +
                            "('flux2-1', 'flux2_vae', 'BIN', '', " +
                            "'flux2_vae.bin', 'flux2_vae.bin', 'flux2-sha', 1, 1, 0, 0)",
                    )
                    db.execSQL(
                        "INSERT INTO utility_models (id, utility_type, model_file_format, " +
                            "huggingface_model_name, remote_filename, local_filename, sha256, " +
                            "size_in_bytes, updated_at, pending_sync, deleted) VALUES " +
                            "('qwen3-1', 'qwen3_text_encoder', 'BIN', '', " +
                            "'qwen3_text_encoder.bin', 'qwen3_text_encoder.bin', 'qwen3-sha', 1, 1, 0, 0)",
                    )
                    db.execSQL(
                        "INSERT INTO utility_models (id, utility_type, model_file_format, " +
                            "huggingface_model_name, remote_filename, local_filename, sha256, " +
                            "size_in_bytes, updated_at, pending_sync, deleted) VALUES " +
                            "('whisper-1', 'whisper', 'BIN', 'ggerganov/whisper.cpp', " +
                            "'ggml-base.en.bin', 'ggml-base.en.bin', 'whisper-sha', 1, 1, 0, 0)",
                    )
                },
            )

        assertEquals(9, migratedDb.version)

        fun countFor(utilityType: String): Int {
            var count = -1
            val cursor =
                migratedDb.query(
                    "SELECT COUNT(*) FROM utility_models WHERE utility_type='$utilityType'",
                )
            cursor.use {
                if (it.moveToFirst()) {
                    count = it.getInt(0)
                }
            }
            return count
        }

        assertEquals(0, countFor("flux2_vae"))
        assertEquals(0, countFor("qwen3_text_encoder"))

        var whisperFile: String? = null
        val rowCursor =
            migratedDb.query("SELECT local_filename FROM utility_models WHERE utility_type='whisper'")
        rowCursor.use {
            if (it.moveToFirst()) {
                whisperFile = it.getString(0)
            }
        }
        assertEquals("ggml-base.en.bin", whisperFile)
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-9-10-001")
    fun scnMigration9To10001_databaseMigration9To10AddsProvidedColumnsAndPreservesRows() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-9-10",
                9,
                listOf(EnclaveDatabaseMigrations.MIGRATION_9_10),
                targetVersion = 10,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO default_models (model_type, local_config_id, api_config_id, " +
                            "tts_provider_id, media_provider_id, live_voice_provider_id, updated_at, " +
                            "pending_sync, deleted) VALUES ('main', NULL, NULL, NULL, NULL, NULL, 42, 0, 0)",
                    )
                },
            )

        assertEquals(10, migratedDb.version)

        val columnTypes =
            buildMap {
                val cursor = migratedDb.query("PRAGMA table_info('default_models')")
                cursor.use {
                    while (it.moveToNext()) {
                        put(
                            it.getString(it.getColumnIndexOrThrow("name")),
                            it.getString(it.getColumnIndexOrThrow("type")),
                        )
                    }
                }
            }
        assertEquals("TEXT", columnTypes["source"]?.uppercase())
        assertEquals("TEXT", columnTypes["provided_model_id"]?.uppercase())

        var sourceIsNull = false
        var providedModelIdIsNull = false
        var storedUpdatedAt = -1
        val rowCursor =
            migratedDb.query(
                "SELECT source, provided_model_id, updated_at FROM default_models WHERE model_type='main'",
            )
        rowCursor.use {
            assertTrue(it.moveToFirst())
            sourceIsNull = it.isNull(0)
            providedModelIdIsNull = it.isNull(1)
            storedUpdatedAt = it.getInt(2)
        }
        assertTrue(sourceIsNull)
        assertTrue(providedModelIdIsNull)
        assertEquals(42, storedUpdatedAt)
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-10-11-001")
    fun scnMigration10To11001_databaseMigration10To11RenamesFastRowToDefault() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-10-11",
                10,
                listOf(EnclaveDatabaseMigrations.MIGRATION_10_11),
                targetVersion = 11,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO default_models (model_type, local_config_id, api_config_id, " +
                            "tts_provider_id, media_provider_id, live_voice_provider_id, source, " +
                            "provided_model_id, updated_at, pending_sync, deleted) VALUES " +
                            "('fast', NULL, NULL, NULL, NULL, NULL, 'PROVIDED', 'catalog-fast', 42, 0, 0)",
                    )
                    db.execSQL(
                        "INSERT INTO default_models (model_type, local_config_id, api_config_id, " +
                            "tts_provider_id, media_provider_id, live_voice_provider_id, source, " +
                            "provided_model_id, updated_at, pending_sync, deleted) VALUES " +
                            "('thinking', NULL, NULL, NULL, NULL, NULL, 'PROVIDED', 'catalog-thinking', 7, 0, 0)",
                    )
                    db.execSQL(
                        "INSERT INTO default_models (model_type, local_config_id, api_config_id, " +
                            "tts_provider_id, media_provider_id, live_voice_provider_id, source, " +
                            "provided_model_id, updated_at, pending_sync, deleted) VALUES " +
                            "('main', NULL, NULL, NULL, NULL, NULL, 'PROVIDED', 'catalog-main', 9, 0, 0)",
                    )
                },
            )

        assertEquals(11, migratedDb.version)

        fun rowFor(modelType: String): Triple<String?, Int, Int>? {
            var row: Triple<String?, Int, Int>? = null
            val cursor =
                migratedDb.query(
                    "SELECT provided_model_id, pending_sync, updated_at FROM default_models WHERE model_type='$modelType'",
                )
            cursor.use {
                if (it.moveToFirst()) {
                    row = Triple(it.getString(0), it.getInt(1), it.getInt(2))
                }
            }
            return row
        }

        // FAST row became the DEFAULT row: same config id, same updated_at,
        // now pending sync so the DEFAULT document pushes.
        assertEquals(Triple("catalog-fast", 1, 42), rowFor("default"))
        assertEquals(null, rowFor("fast"))
        // THINKING and MAIN rows are untouched by the SQL migration.
        assertEquals(Triple("catalog-thinking", 0, 7), rowFor("thinking"))
        assertEquals(Triple("catalog-main", 0, 9), rowFor("main"))
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-10-11-002")
    fun scnMigration10To11002_softDeletedFastRowStaysFastAfter10To11() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-10-11-deleted-fast",
                10,
                listOf(EnclaveDatabaseMigrations.MIGRATION_10_11),
                targetVersion = 11,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO default_models (model_type, local_config_id, api_config_id, " +
                            "tts_provider_id, media_provider_id, live_voice_provider_id, source, " +
                            "provided_model_id, updated_at, pending_sync, deleted) VALUES " +
                            "('fast', NULL, NULL, NULL, NULL, NULL, 'PROVIDED', 'catalog-fast', 42, 1, 1)",
                    )
                },
            )

        assertEquals(11, migratedDb.version)

        var fastRow: Pair<Int, Int>? = null
        var defaultExists = false
        val fastCursor =
            migratedDb.query(
                "SELECT pending_sync, deleted FROM default_models WHERE model_type='fast'",
            )
        fastCursor.use {
            if (it.moveToFirst()) {
                fastRow = it.getInt(0) to it.getInt(1)
            }
        }
        val defaultCursor =
            migratedDb.query(
                "SELECT COUNT(*) FROM default_models WHERE model_type='default'",
            )
        defaultCursor.use {
            defaultExists = it.moveToFirst() && it.getInt(0) > 0
        }

        // Soft-deleted fast row stays a fast tombstone (B-1); no DEFAULT
        // row is created from it.
        assertEquals(1 to 1, fastRow)
        assertFalse(defaultExists)
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-11-12-001")
    fun scnMigration11To12001_databaseMigration11To12DropsSignatureAndPreservesRows() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-11-12",
                11,
                listOf(EnclaveDatabaseMigrations.MIGRATION_11_12),
                targetVersion = 12,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO api_credentials (id, display_name, provider, base_url, " +
                            "credential_alias, encrypted_api_key, api_key_signature, created_at, " +
                            "updated_at, pending_sync, deleted) VALUES ('cred-1', 'Vaulted', 'OPENAI', " +
                            "NULL, 'vaulted:cred-9', NULL, 'hmacv1:deadbeef', 1, 2, 0, 0)",
                    )
                    db.execSQL(
                        "INSERT INTO api_model_configurations (id, api_credentials_id, display_name, " +
                            "model_id, is_multimodal, custom_headers, max_tokens, context_window, " +
                            "temperature, top_p, min_p, frequency_penalty, presence_penalty, " +
                            "system_prompt, max_tokens_disabled, temperature_disabled, " +
                            "top_p_disabled, top_k_disabled, min_p_disabled, " +
                            "frequency_penalty_disabled, presence_penalty_disabled, " +
                            "include_reasoning_content_on_request, updated_at, pending_sync, deleted) " +
                            "VALUES ('cfg-1', 'cred-1', 'Preset', '', 0, '', 4096, 128000, 0.7, 1.0, " +
                            "0.0, 0.0, 0.0, '', 0, 0, 0, 0, 0, 0, 0, 0, 2, 0, 0)",
                    )
                },
            )

        assertEquals(12, migratedDb.version)

        val migratedColumnNames = columnNames(migratedDb, "api_credentials")
        assertFalse(migratedColumnNames.contains("api_key_signature"))
        assertTrue(migratedColumnNames.contains("credential_alias"))
        assertTrue(migratedColumnNames.contains("encrypted_api_key"))

        val migratedIndexNames = indexNames(migratedDb, "api_credentials")
        assertFalse(migratedIndexNames.contains("index_api_credentials_api_key_signature"))
        assertTrue(migratedIndexNames.contains("index_api_credentials_credential_alias"))

        var alias: String? = null
        var pendingSync = -1
        val credCursor =
            migratedDb.query(
                "SELECT credential_alias, pending_sync FROM api_credentials WHERE id='cred-1'",
            )
        credCursor.use {
            if (it.moveToFirst()) {
                alias = it.getString(0)
                pendingSync = it.getInt(1)
            }
        }
        assertEquals("vaulted:cred-9", alias)
        // Seeded pending_sync=0; the migration marks every row pending so
        // already-synced docs re-push once and shed the retired field.
        assertEquals(1, pendingSync)

        var configCount = -1
        val configCursor =
            migratedDb.query(
                "SELECT COUNT(*) FROM api_model_configurations WHERE id='cfg-1'",
            )
        configCursor.use {
            if (it.moveToFirst()) {
                configCount = it.getInt(0)
            }
        }
        assertEquals(1, configCount)
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-12-13-001")
    fun scnMigration12To13001_databaseMigration12To13AddsFailureKindAndPreservesRows() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-12-13",
                12,
                listOf(EnclaveDatabaseMigrations.MIGRATION_12_13),
                targetVersion = 13,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO chat (id, name, created, last_modified, pinned, pending_sync, updated_at, deleted) " +
                            "VALUES ('chat-1', 'preserved', 1, 1, 0, 0, 1, 0)",
                    )
                    db.execSQL(
                        "INSERT INTO message (id, chat_id, content, role, message_state, pending_sync, updated_at, deleted) " +
                            "VALUES ('msg-complete', 'chat-1', 'done', 'ASSISTANT', 'COMPLETE', 0, 7, 0)",
                    )
                    db.execSQL(
                        "INSERT INTO message (id, chat_id, content, role, message_state, pending_sync, updated_at, deleted) " +
                            "VALUES ('msg-processing', 'chat-1', 'partial', 'ASSISTANT', 'PROCESSING', 0, 8, 0)",
                    )
                },
            )

        assertEquals(13, migratedDb.version)
        assertTrue(columnNames(migratedDb, "message").contains("failure_kind"))

        var keptState = ""
        var keptContent = ""
        var failureKindIsNull = false
        val cursor =
            migratedDb.query(
                "SELECT message_state, content, failure_kind FROM message WHERE id='msg-complete'",
            )
        cursor.use {
            assertTrue(it.moveToFirst())
            keptState = it.getString(0)
            keptContent = it.getString(1)
            failureKindIsNull = it.isNull(2)
        }
        assertEquals("COMPLETE", keptState)
        assertEquals("done", keptContent)
        assertTrue(failureKindIsNull)

        var processingState = ""
        val processingCursor =
            migratedDb.query("SELECT message_state FROM message WHERE id='msg-processing'")
        processingCursor.use {
            assertTrue(it.moveToFirst())
            processingState = it.getString(0)
        }
        assertEquals("PROCESSING", processingState)
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-14-15-001")
    fun scnMigration14To15001_databaseMigration14To15PurgesRetiredSlots() {
        // The 14.json schema lands in a parallel ticket, so this branch
        // cannot use MigrationTestHelper.createDatabase(name, 14). The
        // v15 in-memory schema has the same tables/columns as v13 for
        // these three tables, so seed raw legacy rows here and invoke
        // the migration object directly on the SupportSQLiteDatabase.
        val db =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    EnclaveDatabase::class.java,
                ).allowMainThreadQueries()
                .build()
        try {
            val sqliteDb = db.openHelper.writableDatabase
            sqliteDb.execSQL(
                "INSERT INTO chat (id, name, created, last_modified, pinned, pending_sync, updated_at, deleted) " +
                    "VALUES ('chat-1', 'preserved', 1, 1, 0, 0, 1, 0)",
            )
            // model_type is the PK, so one live 'thinking' row plus one
            // tombstone 'fast' row cover both deleted states.
            sqliteDb.execSQL(
                "INSERT INTO default_models (model_type, local_config_id, api_config_id, " +
                    "tts_provider_id, media_provider_id, live_voice_provider_id, source, " +
                    "provided_model_id, updated_at, pending_sync, deleted) VALUES " +
                    "('thinking', NULL, NULL, NULL, NULL, NULL, NULL, NULL, 1, 0, 0)",
            )
            sqliteDb.execSQL(
                "INSERT INTO default_models (model_type, local_config_id, api_config_id, " +
                    "tts_provider_id, media_provider_id, live_voice_provider_id, source, " +
                    "provided_model_id, updated_at, pending_sync, deleted) VALUES " +
                    "('fast', NULL, NULL, NULL, NULL, NULL, NULL, NULL, 1, 0, 1)",
            )
            sqliteDb.execSQL(
                "INSERT INTO default_models (model_type, local_config_id, api_config_id, " +
                    "tts_provider_id, media_provider_id, live_voice_provider_id, source, " +
                    "provided_model_id, updated_at, pending_sync, deleted) VALUES " +
                    "('default', NULL, NULL, NULL, NULL, NULL, NULL, NULL, 1, 0, 0)",
            )
            sqliteDb.execSQL(
                "INSERT INTO message (id, chat_id, content, role, message_state, model_type, pending_sync, updated_at, deleted) " +
                    "VALUES ('msg-fast', 'chat-1', 'a', 'ASSISTANT', 'COMPLETE', 'fast', 0, 1, 0)",
            )
            sqliteDb.execSQL(
                "INSERT INTO message (id, chat_id, content, role, message_state, model_type, pending_sync, updated_at, deleted) " +
                    "VALUES ('msg-thinking', 'chat-1', 'b', 'ASSISTANT', 'COMPLETE', 'thinking', 0, 1, 0)",
            )
            sqliteDb.execSQL(
                "INSERT INTO message_vision_analysis (id, user_message_id, image_uri, prompt_text, " +
                    "analysis_text, model_type, created_at, updated_at, pending_sync, deleted) VALUES " +
                    "('va-fast', 'msg-fast', 'file:///a.jpg', 'p', 'a', 'fast', 1, 1, 0, 0)",
            )
            sqliteDb.execSQL(
                "INSERT INTO message_vision_analysis (id, user_message_id, image_uri, prompt_text, " +
                    "analysis_text, model_type, created_at, updated_at, pending_sync, deleted) VALUES " +
                    "('va-thinking', 'msg-thinking', 'file:///b.jpg', 'p', 'a', 'thinking', 1, 1, 0, 0)",
            )

            EnclaveDatabaseMigrations.MIGRATION_14_15.migrate(sqliteDb)

            fun legacyCount(table: String): Int {
                var count = -1
                sqliteDb.query("SELECT COUNT(*) FROM $table WHERE model_type IN ('fast', 'thinking')").use {
                    assertTrue(it.moveToFirst())
                    count = it.getInt(0)
                }
                return count
            }
            assertEquals(0, legacyCount("default_models"))
            assertEquals(0, legacyCount("message"))
            assertEquals(0, legacyCount("message_vision_analysis"))

            val defaultTypes =
                buildList {
                    sqliteDb.query("SELECT model_type FROM default_models").use {
                        while (it.moveToNext()) {
                            add(it.getString(0))
                        }
                    }
                }
            assertEquals(listOf("default"), defaultTypes)

            fun modelTypeOf(
                table: String,
                id: String,
            ): String? {
                var value: String? = null
                sqliteDb.query("SELECT model_type FROM $table WHERE id='$id'").use {
                    assertTrue(it.moveToFirst())
                    value = it.getString(0)
                }
                return value
            }
            assertEquals("default", modelTypeOf("message", "msg-fast"))
            assertEquals("default", modelTypeOf("message", "msg-thinking"))
            assertEquals("default", modelTypeOf("message_vision_analysis", "va-fast"))
            assertEquals("default", modelTypeOf("message_vision_analysis", "va-thinking"))
        } finally {
            db.close()
        }
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-1-2-001")
    fun scnMigration1To2001_databaseMigration1To2AddsLiveVoiceProviderAndPreservesRow() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-1-2",
                1,
                listOf(EnclaveDatabaseMigrations.MIGRATION_1_2),
                targetVersion = EnclaveDatabaseMigrations.MIGRATION_1_2.endVersion,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO default_models (model_type, updated_at, pending_sync, deleted) " +
                            "VALUES ('chat', 42, 0, 0)",
                    )
                },
            )

        assertEquals(EnclaveDatabaseMigrations.MIGRATION_1_2.endVersion, migratedDb.version)

        val tableCursor =
            migratedDb.query(
                "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
                arrayOf("live_voice_providers"),
            )
        assertTrue(tableCursor.use { it.count == 1 })

        val columnNames =
            buildList {
                val cursor = migratedDb.query("PRAGMA table_info('default_models')")
                cursor.use {
                    while (it.moveToNext()) {
                        add(it.getString(it.getColumnIndexOrThrow("name")))
                    }
                }
            }
        assertTrue(columnNames.contains("live_voice_provider_id"))

        var rowFound = false
        var liveVoiceProviderIsNull = false
        var storedUpdatedAt = -1
        val rowCursor =
            migratedDb.query(
                "SELECT live_voice_provider_id, updated_at FROM default_models WHERE model_type='chat'",
            )
        rowCursor.use {
            rowFound = it.moveToFirst()
            if (rowFound) {
                liveVoiceProviderIsNull = it.isNull(0)
                storedUpdatedAt = it.getInt(1)
            }
        }
        assertTrue(rowFound)
        assertTrue(liveVoiceProviderIsNull)
        assertEquals(42, storedUpdatedAt)
    }

    // ENC-506 certification: every prior release schema (1, 2, 3, 4)
    // upgrades cleanly to current (5). Version 1 is exercised since
    // ENC-649 added MIGRATION_1_2 and removed the production destructive
    // fallback, so v1 now has a preserved-data path like the rest.
    // ENC-557/Chomp: shared PRAGMA readers so schema asserts stay one-liners.
    private fun columnNames(
        db: androidx.sqlite.db.SupportSQLiteDatabase,
        table: String,
    ): List<String> =
        buildList {
            val cursor = db.query("PRAGMA table_info('$table')")
            cursor.use {
                while (it.moveToNext()) {
                    add(it.getString(it.getColumnIndexOrThrow("name")))
                }
            }
        }

    private fun indexNames(
        db: androidx.sqlite.db.SupportSQLiteDatabase,
        table: String,
    ): List<String> =
        buildList {
            val cursor = db.query("PRAGMA index_list('$table')")
            cursor.use {
                while (it.moveToNext()) {
                    add(it.getString(it.getColumnIndexOrThrow("name")))
                }
            }
        }

    private fun runMigrationPath(
        dbName: String,
        startVersion: Int,
        migrations: List<androidx.room.migration.Migration>,
        targetVersion: Int = 5,
        seed: (androidx.sqlite.db.SupportSQLiteDatabase) -> Unit = {},
    ): androidx.sqlite.db.SupportSQLiteDatabase {
        val helper =
            MigrationTestHelper(
                InstrumentationRegistry.getInstrumentation(),
                EnclaveDatabase::class.java,
                emptyList(),
                FrameworkSQLiteOpenHelperFactory(),
            )
        helper.createDatabase(dbName, startVersion).apply {
            seed(this)
            close()
        }
        return helper.runMigrationsAndValidate(
            dbName,
            targetVersion,
            true,
            *migrations.toTypedArray(),
        )
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-2-3-001")
    fun scnMigration2To3001_databaseMigration2To3AddsReasoningBudget() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-2-3",
                2,
                listOf(EnclaveDatabaseMigrations.MIGRATION_2_3),
                targetVersion = EnclaveDatabaseMigrations.MIGRATION_2_3.endVersion,
            )
        assertEquals(EnclaveDatabaseMigrations.MIGRATION_2_3.endVersion, migratedDb.version)
        val cursor = migratedDb.query("PRAGMA table_info('local_model_configurations')")
        var columnType = ""
        var defaultValue: String? = null
        cursor.use {
            while (it.moveToNext()) {
                if (it.getString(it.getColumnIndexOrThrow("name")) == "reasoning_budget") {
                    columnType = it.getString(it.getColumnIndexOrThrow("type"))
                    defaultValue = it.getString(it.getColumnIndexOrThrow("dflt_value"))
                }
            }
        }
        assertEquals("INTEGER", columnType.uppercase())
        assertEquals("1024", defaultValue)
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-13-14-001")
    fun migration13To14_migratesAlbumsMediaAndDocumentsPreservingIds() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-13-14",
                13,
                listOf(EnclaveDatabaseMigrations.MIGRATION_13_14),
                targetVersion = 14,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO chat (id, name, created, last_modified, pinned, pending_sync, updated_at, deleted) " +
                            "VALUES ('chat-1', 'My Chat', 100, 200, 0, 0, 200, 0)",
                    )
                    db.execSQL(
                        "INSERT INTO message (id, chat_id, content, role, message_state, pending_sync, updated_at, deleted) " +
                            "VALUES ('msg-1', 'chat-1', 'hello', 'ASSISTANT', 'COMPLETE', 0, 200, 0)",
                    )
                    db.execSQL(
                        "INSERT INTO studio_albums (id, name, pending_sync, updated_at, deleted) " +
                            "VALUES ('album-1', 'Trips', 0, 1000, 0), ('album-del', 'Old', 1, 1100, 1)",
                    )
                    db.execSQL(
                        "INSERT INTO studio_gallery (id, prompt, mediaUri, mediaType, createdAt, albumId, remoteUrl, " +
                            "remoteThumbnailUrl, syncStatus, pending_sync, updated_at, deleted, staging_remote_url) " +
                            "VALUES " +
                            "('media-1', 'Mountain', 'file:///m1.png', 'IMAGE', 1200, 'album-1', 'https://r/1', 'https://t/1', 'UPLOADED', 0, 1250, 0, NULL), " +
                            "('media-default', 'Clip', 'file:///m2.mp4', 'VIDEO', 1300, NULL, NULL, NULL, 'PENDING_UPLOAD', 1, 1350, 0, 'https://s/2'), " +
                            "('media-music', 'Track', 'file:///m3.mp3', 'MUSIC', 1310, 'missing-album', NULL, NULL, 'LOCAL_ONLY', 0, 1360, 0, NULL), " +
                            "('media-audio', 'Voice', 'file:///m4.mp3', 'AUDIO', 1320, NULL, NULL, NULL, 'LOCAL_ONLY', 0, 1370, 1, NULL)",
                    )
                    db.execSQL(
                        "INSERT INTO documents (id, message_id, json, title, author, target_format, created_at, updated_at, deleted, pending_sync) " +
                            "VALUES " +
                            "('doc-pdf', 'msg-1', '{\"blocks\":[]}', 'Report', 'Alice', 'PDF', 1400, 1450, 0, 0), " +
                            "('doc-word', 'msg-1', '{\"blocks\":[]}', 'Spec', NULL, 'WORD', 1500, 1550, 0, 1), " +
                            "('doc-md', 'msg-1', '{\"blocks\":[]}', 'Notes', 'Bob', 'MARKDOWN', 1600, 1650, 0, 0), " +
                            "('doc-txt', 'msg-1', '{\"blocks\":[]}', 'Plain', NULL, 'PLAIN_TEXT', 1700, 1750, 0, 0), " +
                            "('doc-xls', 'msg-1', '{\"blocks\":[]}', 'Sheet', NULL, 'EXCEL', 1800, 1850, 0, 0), " +
                            "('doc-ppt', 'msg-1', '{\"blocks\":[]}', 'Deck', NULL, 'POWERPOINT', 1900, 1950, 0, 0), " +
                            "('doc-null', 'msg-1', '{\"blocks\":[]}', 'Unset', NULL, NULL, 2000, 2050, 1, 1)",
                    )
                },
            )

        assertEquals(14, migratedDb.version)
        val oldTables =
            buildList {
                val c =
                    migratedDb.query(
                        "SELECT name FROM sqlite_master WHERE type='table' AND name IN ('studio_gallery', 'studio_albums', 'documents')",
                    )
                c.use { while (it.moveToNext()) add(it.getString(0)) }
            }
        assertTrue(oldTables.isEmpty(), "Expected legacy tables to be dropped, found $oldTables")

        migratedDb.query("SELECT id, name, segment, created_at, updated_at, deleted, pending_sync FROM library_folders ORDER BY id").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("album-1", c.getString(0))
            assertEquals("Trips", c.getString(1))
            assertEquals("MEDIA", c.getString(2))
            assertEquals(1000L, c.getLong(3))
            assertEquals(1000L, c.getLong(4))
            assertEquals(0, c.getInt(5))
            assertEquals(0, c.getInt(6))
            assertTrue(c.moveToNext())
            assertEquals("album-del", c.getString(0))
            assertEquals(1, c.getInt(5))
            assertEquals(1, c.getInt(6))
        }

        data class Row(
            val id: String,
            val segment: String,
            val sourceKind: String,
            val folderId: String?,
            val mimeType: String,
            val localUri: String,
            val remoteUrl: String?,
            val remotePreviewUrl: String?,
            val syncStatus: String,
            val chatId: String?,
            val messageId: String?,
            val targetFormat: String?,
            val documentJson: String?,
            val stagingRemoteUrl: String?,
            val author: String?,
            val pendingSync: Int,
            val prompt: String?,
            val title: String,
            val mediaType: String?,
            val modifiedAt: Long,
            val deleted: Int,
        )

        val rows =
            buildMap {
                migratedDb
                    .query(
                        "SELECT id, segment, source_kind, folder_id, mime_type, local_uri, remote_url, remote_preview_url, " +
                            "sync_status, chat_id, message_id, target_format, document_json, staging_remote_url, author, " +
                            "pending_sync, prompt, title, media_type, modified_at, deleted " +
                            "FROM library_items ORDER BY id",
                    ).use { c ->
                        while (c.moveToNext()) {
                            val row =
                                Row(
                                    id = c.getString(0),
                                    segment = c.getString(1),
                                    sourceKind = c.getString(2),
                                    folderId = if (c.isNull(3)) null else c.getString(3),
                                    mimeType = c.getString(4),
                                    localUri = c.getString(5),
                                    remoteUrl = if (c.isNull(6)) null else c.getString(6),
                                    remotePreviewUrl = if (c.isNull(7)) null else c.getString(7),
                                    syncStatus = c.getString(8),
                                    chatId = if (c.isNull(9)) null else c.getString(9),
                                    messageId = if (c.isNull(10)) null else c.getString(10),
                                    targetFormat = if (c.isNull(11)) null else c.getString(11),
                                    documentJson = if (c.isNull(12)) null else c.getString(12),
                                    stagingRemoteUrl = if (c.isNull(13)) null else c.getString(13),
                                    author = if (c.isNull(14)) null else c.getString(14),
                                    pendingSync = c.getInt(15),
                                    prompt = if (c.isNull(16)) null else c.getString(16),
                                    title = c.getString(17),
                                    mediaType = if (c.isNull(18)) null else c.getString(18),
                                    modifiedAt = c.getLong(19),
                                    deleted = c.getInt(20),
                                )
                            put(row.id, row)
                        }
                    }
            }

        assertEquals(11, rows.size)

        val docPdf = rows.getValue("doc-pdf")
        assertEquals("DOCUMENTS", docPdf.segment)
        assertEquals("DOCGEN", docPdf.sourceKind)
        assertNull(docPdf.folderId)
        assertEquals("application/pdf", docPdf.mimeType)
        assertEquals("LOCAL_ONLY", docPdf.syncStatus)
        assertEquals("chat-1", docPdf.chatId)
        assertEquals("msg-1", docPdf.messageId)
        assertEquals("PDF", docPdf.targetFormat)
        assertEquals("{\"blocks\":[]}", docPdf.documentJson)
        assertEquals("Alice", docPdf.author)
        assertEquals("Report", docPdf.title)
        assertEquals(0, docPdf.pendingSync)
        assertEquals(1450L, docPdf.modifiedAt)
        assertEquals(0, docPdf.deleted)

        assertEquals("application/vnd.openxmlformats-officedocument.wordprocessingml.document", rows.getValue("doc-word").mimeType)
        assertEquals("WORD", rows.getValue("doc-word").targetFormat)
        assertEquals(1, rows.getValue("doc-word").pendingSync)
        assertEquals("text/markdown", rows.getValue("doc-md").mimeType)
        assertEquals("Bob", rows.getValue("doc-md").author)
        assertEquals("text/plain", rows.getValue("doc-txt").mimeType)
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", rows.getValue("doc-xls").mimeType)
        assertEquals("application/vnd.openxmlformats-officedocument.presentationml.presentation", rows.getValue("doc-ppt").mimeType)

        val docNull = rows.getValue("doc-null")
        assertEquals("application/pdf", docNull.mimeType)
        assertNull(docNull.targetFormat)
        assertEquals(1, docNull.deleted)
        assertEquals(1, docNull.pendingSync)

        val media1 = rows.getValue("media-1")
        assertEquals("MEDIA", media1.segment)
        assertEquals("STUDIO_MEDIA", media1.sourceKind)
        assertEquals("album-1", media1.folderId)
        assertEquals("image/png", media1.mimeType)
        assertEquals("file:///m1.png", media1.localUri)
        assertEquals("https://r/1", media1.remoteUrl)
        assertEquals("https://t/1", media1.remotePreviewUrl)
        assertEquals("UPLOADED", media1.syncStatus)
        assertEquals("Mountain", media1.prompt)
        assertEquals("Mountain", media1.title)
        assertEquals("IMAGE", media1.mediaType)
        assertEquals(0, media1.pendingSync)
        assertEquals(1250L, media1.modifiedAt)
        assertEquals(0, media1.deleted)

        val mediaDefault = rows.getValue("media-default")
        assertNull(mediaDefault.folderId)
        assertEquals("video/mp4", mediaDefault.mimeType)
        assertEquals("VIDEO", mediaDefault.mediaType)
        assertEquals("PENDING_UPLOAD", mediaDefault.syncStatus)
        assertEquals("https://s/2", mediaDefault.stagingRemoteUrl)
        assertEquals(1, mediaDefault.pendingSync)

        val mediaMusic = rows.getValue("media-music")
        assertNull(mediaMusic.folderId)
        assertEquals("audio/mpeg", mediaMusic.mimeType)
        assertEquals("MUSIC", mediaMusic.mediaType)

        val mediaAudio = rows.getValue("media-audio")
        assertEquals("audio/mpeg", mediaAudio.mimeType)
        assertEquals("AUDIO", mediaAudio.mediaType)
        assertEquals(1, mediaAudio.deleted)
    }

    @ParameterizedTest(name = "SCN-UPGRADE-{0}-CURRENT-001")
    @MethodSource("priorSchemaVersions")
    fun upgradePathToCurrent(startVersion: Int) {
        val migrations =
            EnclaveDatabaseMigrations.ALL_MIGRATIONS.filter { it.startVersion >= startVersion }
        val migratedDb =
            runMigrationPath(
                "migration-test-db-$startVersion-current",
                startVersion,
                migrations,
                targetVersion = EnclaveDatabaseMigrations.CURRENT_VERSION,
            )
        assertEquals(EnclaveDatabaseMigrations.CURRENT_VERSION, migratedDb.version)
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-15-16-001")
    fun migration15To16_addsLibraryItemStatesTable() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-15-16",
                15,
                listOf(EnclaveDatabaseMigrations.MIGRATION_15_16),
                targetVersion = 16,
            )

        assertEquals(16, migratedDb.version)
        val columnNames =
            buildList {
                migratedDb.query("PRAGMA table_info('library_item_states')").use { c ->
                    val nameIndex = c.getColumnIndexOrThrow("name")
                    while (c.moveToNext()) add(c.getString(nameIndex))
                }
            }
        assertEquals(
            listOf("library_item_id", "state_json", "updated_at", "pending_sync", "sync_status", "deleted"),
            columnNames,
        )

        migratedDb.execSQL(
            "INSERT INTO library_item_states (library_item_id, state_json, updated_at, pending_sync, sync_status, deleted) " +
                "VALUES ('item-1', 'encrypted-json', 100, 1, 'LOCAL_ONLY', 0)",
        )
        migratedDb.query("SELECT state_json, updated_at FROM library_item_states WHERE library_item_id = 'item-1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("encrypted-json", c.getString(0))
            assertEquals(100L, c.getLong(1))
        }
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-16-17-001")
    fun migration16To17_addsServerContentHashesTableAndPreservesRows() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-16-17",
                16,
                listOf(EnclaveDatabaseMigrations.MIGRATION_16_17),
                targetVersion = 17,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO chat (id, name, created, last_modified, pinned, pending_sync, updated_at, deleted) " +
                            "VALUES ('chat-1', 'preserved', 1, 1, 0, 0, 1, 0)",
                    )
                },
            )

        assertEquals(17, migratedDb.version)

        var chatName: String? = null
        val rowCursor = migratedDb.query("SELECT name FROM chat WHERE id='chat-1'")
        rowCursor.use {
            if (it.moveToFirst()) {
                chatName = it.getString(0)
            }
        }
        assertEquals("preserved", chatName)

        val tableCursor =
            migratedDb.query(
                "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
                arrayOf("server_content_hashes"),
            )
        assertTrue(tableCursor.use { it.count == 1 })

        assertEquals(
            listOf("collection_path", "entity_id", "field", "content_hash_sha3_hex"),
            columnNames(migratedDb, "server_content_hashes"),
        )

        var hashCount = -1
        val countCursor = migratedDb.query("SELECT COUNT(*) FROM server_content_hashes")
        countCursor.use {
            if (it.moveToFirst()) {
                hashCount = it.getInt(0)
            }
        }
        assertEquals(0, hashCount)
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-17-18-001")
    fun migration17To18_dropsDocgenColumnsAndRowsAndKeepsLibraryRows() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-17-18",
                17,
                listOf(EnclaveDatabaseMigrations.MIGRATION_17_18),
                targetVersion = 18,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO library_items (id, title, mime_type, size_bytes, segment, " +
                            "pinned_in_library, pinned_to_history, created_at, modified_at, source_kind, " +
                            "sync_status, local_uri, is_interactive_html, document_json, target_format, " +
                            "pending_sync, updated_at, deleted) VALUES " +
                            "('docgen-1', 'Legacy Doc', 'application/pdf', 10, 'DOCUMENTS', 0, 0, 1, 1, " +
                            "'DOCGEN', 'SYNCED', 'file:///legacy.pdf', 0, '{\"blocks\":[]}', 'WORD', 0, 1, 0), " +
                            "('cac-1', 'Kept Doc', 'text/html', 20, 'DOCUMENTS', 0, 0, 1, 1, " +
                            "'CAC', 'SYNCED', 'file:///kept.html', 1, NULL, NULL, 0, 1, 0)",
                    )
                },
            )

        assertEquals(18, migratedDb.version)

        val columns = columnNames(migratedDb, "library_items")
        assertFalse("document_json" in columns)
        assertFalse("target_format" in columns)
        assertTrue("extracted_text" in columns)
        assertTrue("source_kind" in columns)

        val ids =
            buildList {
                val cursor = migratedDb.query("SELECT id FROM library_items ORDER BY id")
                cursor.use {
                    while (it.moveToNext()) {
                        add(it.getString(0))
                    }
                }
            }
        assertEquals(listOf("cac-1"), ids)

        val vecTable =
            migratedDb.query(
                "SELECT name FROM sqlite_master WHERE type='table' AND name='artifact_block_embeddings'",
            )
        assertTrue(vecTable.use { it.count == 0 })
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-18-19-001")
    fun migration18To19_addsOutboxColumnsAndKeepsBindingRows() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-18-19",
                18,
                listOf(EnclaveDatabaseMigrations.MIGRATION_18_19),
                targetVersion = 19,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO cac_chat_bindings (chat_id, session_id, daemon_url, environment, " +
                            "project, status, created_at, updated_at, pending_stop, workdir) VALUES " +
                            "('chat-1', 'session-1', 'https://daemon.example.com/mcp', 'stratum', " +
                            "'enclave', 'RUNNING', 100, 100, 0, '/workspace')",
                    )
                },
            )

        assertEquals(19, migratedDb.version)

        val columns = columnNames(migratedDb, "cac_chat_bindings")
        assertTrue("outbox_dir" in columns)
        assertTrue("outbox_guidance" in columns)

        val cursor =
            migratedDb.query(
                "SELECT chat_id, workdir, outbox_dir, outbox_guidance FROM cac_chat_bindings",
            )
        cursor.use {
            assertTrue(it.moveToFirst())
            assertEquals("chat-1", it.getString(0))
            assertEquals("/workspace", it.getString(1))
            assertEquals("", it.getString(2))
            assertEquals("", it.getString(3))
            assertFalse(it.moveToNext())
        }
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-19-20-001")
    fun migration19To20_addsFailureCorrelationIdAndKeepsMessageRows() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-19-20",
                19,
                listOf(EnclaveDatabaseMigrations.MIGRATION_19_20),
                targetVersion = 20,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO chat (id, name, created, last_modified, pinned, pending_sync, updated_at, deleted) " +
                            "VALUES ('chat-1', 'Test Chat', 100, 100, 0, 0, 100, 0)",
                    )
                    db.execSQL(
                        "INSERT INTO message (id, chat_id, content, role, message_state, failure_kind, " +
                            "pending_sync, updated_at, deleted) VALUES " +
                            "('assistant-1', 'chat-1', 'partial answer', 'ASSISTANT', 'FAILED', 'UNKNOWN', 0, 100, 0)",
                    )
                },
            )

        assertEquals(20, migratedDb.version)

        val columns = columnNames(migratedDb, "message")
        assertTrue("failure_kind" in columns)
        assertTrue("failure_correlation_id" in columns)

        val cursor =
            migratedDb.query(
                "SELECT id, message_state, failure_kind, failure_correlation_id FROM message",
            )
        cursor.use {
            assertTrue(it.moveToFirst())
            assertEquals("assistant-1", it.getString(0))
            assertEquals("FAILED", it.getString(1))
            assertEquals("UNKNOWN", it.getString(2))
            assertNull(it.getString(3))
            assertFalse(it.moveToNext())
        }
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-20-21-001")
    fun migration20To21_addsLivingDocumentEditContextColumnsAndKeepsBindingRows() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-20-21",
                20,
                listOf(EnclaveDatabaseMigrations.MIGRATION_20_21),
                targetVersion = 21,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO cac_chat_bindings (chat_id, session_id, daemon_url, environment, " +
                            "project, status, created_at, updated_at, pending_stop, workdir, " +
                            "outbox_dir, outbox_guidance) VALUES " +
                            "('chat-1', 'session-1', 'https://daemon.example.com/mcp', 'stratum', " +
                            "'enclave', 'RUNNING', 100, 100, 0, '/workspace', 'outbox', 'guidance')",
                    )
                },
            )

        assertEquals(21, migratedDb.version)

        val columns = columnNames(migratedDb, "cac_chat_bindings")
        assertTrue("replaces_item_id" in columns)
        assertTrue("current_state_json" in columns)
        assertTrue("schema_json" in columns)
        assertTrue("living_document_title" in columns)

        val cursor =
            migratedDb.query(
                "SELECT chat_id, workdir, replaces_item_id, current_state_json, schema_json, " +
                    "living_document_title FROM cac_chat_bindings",
            )
        cursor.use {
            assertTrue(it.moveToFirst())
            assertEquals("chat-1", it.getString(0))
            assertEquals("/workspace", it.getString(1))
            assertNull(it.getString(2))
            assertNull(it.getString(3))
            assertNull(it.getString(4))
            assertNull(it.getString(5))
            assertFalse(it.moveToNext())
        }
    }

    @Test
    @org.junit.jupiter.api.DisplayName("SCN-MIGRATION-21-22-001")
    fun migration21To22_addsOpenaiApiModeAndKeepsCredentialRows() {
        val migratedDb =
            runMigrationPath(
                "migration-test-db-21-22",
                21,
                listOf(EnclaveDatabaseMigrations.MIGRATION_21_22),
                targetVersion = 22,
                seed = { db ->
                    db.execSQL(
                        "INSERT INTO api_credentials (id, display_name, provider, base_url, " +
                            "credential_alias, encrypted_api_key, created_at, updated_at, pending_sync, deleted) VALUES " +
                            "('cred-row-1', 'Main', 'OPENAI', 'https://proxy.example.test/v1', 'vaulted:cred-1', NULL, 100, 100, 0, 0)",
                    )
                },
            )

        assertEquals(22, migratedDb.version)

        val columns = columnNames(migratedDb, "api_credentials")
        assertTrue("openai_api_mode" in columns)
        assertTrue("base_url" in columns)

        val cursor =
            migratedDb.query(
                "SELECT id, display_name, base_url, openai_api_mode FROM api_credentials",
            )
        cursor.use {
            assertTrue(it.moveToFirst())
            assertEquals("cred-row-1", it.getString(0))
            assertEquals("Main", it.getString(1))
            assertEquals("https://proxy.example.test/v1", it.getString(2))
            assertNull(it.getString(3))
            assertFalse(it.moveToNext())
        }
    }

    companion object {
        @JvmStatic
        fun priorSchemaVersions(): List<Int> =
            EnclaveDatabaseMigrations.ALL_MIGRATIONS.map { it.startVersion }
    }
}
