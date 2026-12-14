package com.browntowndev.enclave.core.infrastructure.data.local

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import io.requery.android.database.sqlite.SQLiteDatabase
import io.requery.android.database.sqlite.SQLiteDatabaseConfiguration
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

@ExtendWith(RobolectricExtension::class)
class SQLiteVecInstallerTest {
    @Test
    fun installSQLiteVecExtension_apkContainsSupportedAbi_extractsLibraryAndReturnsSuffixlessPath() {
        val tempDir = Files.createTempDirectory("sqlite-vec-installer").toFile()
        val apkFile = File(tempDir, "base.apk")
        val outputDir = File(tempDir, "no_backup")
        val libraryBytes = byteArrayOf(1, 2, 3, 4)
        writeZipEntry(
            zipFile = apkFile,
            entryName = "lib/arm64-v8a/libsqlite_vec.so",
            bytes = libraryBytes,
        )

        val path =
            SQLiteVecInstaller.installSQLiteVecExtension(
                apkSourceFiles = listOf(apkFile),
                outputDirectory = outputDir,
                supportedAbis = listOf("arm64-v8a"),
            )

        assertEquals(File(outputDir, "libsqlite_vec").absolutePath, path)
        assertEquals(libraryBytes.toList(), File(outputDir, "libsqlite_vec.so").readBytes().toList())
    }

    @Test
    fun configureSQLiteVecExtension_configuration_addsNativeExtension() {
        val configuration =
            SQLiteDatabaseConfiguration(
                "/data/data/com.browntowndev.enclave/databases/enclave.db",
                SQLiteDatabase.OPEN_READWRITE,
            )
        val extensionPath = "/data/app/example/lib/arm64/libsqlite_vec"

        val updatedConfiguration =
            SQLiteVecInstaller.configureSQLiteVecExtension(
                configuration = configuration,
                extensionPath = extensionPath,
            )

        assertSame(configuration, updatedConfiguration)
        assertEquals(1, updatedConfiguration.customExtensions.size)
        assertEquals(extensionPath, updatedConfiguration.customExtensions.single().path)
        assertEquals(
            SQLiteVecInstaller.SQLITE_VEC_ENTRY_POINT,
            updatedConfiguration.customExtensions.single().entryPoint,
        )
    }

    // Plain tables stand in for the vec0 virtual tables: the prune SQL
    // only touches the id column (DELETE ... WHERE id NOT IN ...), which
    // behaves identically on both.
    @Test
    fun pruneOrphanedEmbeddings_deletesOrphansAndKeepsValidRows() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val helper = openHelper(context, "sqlite-vec-prune-test.db")
        try {
            val db = helper.writableDatabase
            db.execSQL("CREATE TABLE message (id TEXT PRIMARY KEY)")
            db.execSQL("CREATE TABLE memories (id TEXT PRIMARY KEY)")
            db.execSQL("CREATE TABLE document_embeddings (id TEXT PRIMARY KEY, vector BLOB)")
            db.execSQL("CREATE TABLE memory_embeddings (id TEXT PRIMARY KEY, vector BLOB)")
            db.execSQL("CREATE TABLE artifact_block_embeddings (id TEXT PRIMARY KEY, vector BLOB)")

            db.execSQL("INSERT INTO message (id) VALUES ('msg-1')")
            db.execSQL("INSERT INTO memories (id) VALUES ('mem-1')")
            db.execSQL("INSERT INTO document_embeddings (id, vector) VALUES ('msg-1', X'00')")
            db.execSQL("INSERT INTO document_embeddings (id, vector) VALUES ('orphan-msg', X'00')")
            db.execSQL("INSERT INTO memory_embeddings (id, vector) VALUES ('mem-1', X'00')")
            db.execSQL("INSERT INTO memory_embeddings (id, vector) VALUES ('orphan-mem', X'00')")
            db.execSQL("INSERT INTO artifact_block_embeddings (id, vector) VALUES ('orphan-artifact_0', X'00')")

            SQLiteVecInstaller.pruneOrphanedEmbeddings(db, FakeLoggingPort())

            assertEquals(listOf("msg-1"), idsIn(db, "document_embeddings"))
            assertEquals(listOf("mem-1"), idsIn(db, "memory_embeddings"))
            // artifact_block_embeddings has no single-row parent and is not pruned.
            assertEquals(listOf("orphan-artifact_0"), idsIn(db, "artifact_block_embeddings"))
        } finally {
            helper.close()
            context.deleteDatabase("sqlite-vec-prune-test.db")
        }
    }

    @Test
    fun pruneOrphanedEmbeddings_missingTables_doesNotThrowOrDelete() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val helper = openHelper(context, "sqlite-vec-prune-missing-test.db")
        try {
            val db = helper.writableDatabase
            // document_embeddings and its parent memories are absent on
            // purpose; memory_embeddings exists without its parent.
            db.execSQL("CREATE TABLE message (id TEXT PRIMARY KEY)")
            db.execSQL("CREATE TABLE memory_embeddings (id TEXT PRIMARY KEY, vector BLOB)")
            db.execSQL("INSERT INTO message (id) VALUES ('msg-1')")
            db.execSQL("INSERT INTO memory_embeddings (id, vector) VALUES ('mem-1', X'00')")

            SQLiteVecInstaller.pruneOrphanedEmbeddings(db, FakeLoggingPort())

            assertEquals(listOf("mem-1"), idsIn(db, "memory_embeddings"))
        } finally {
            helper.close()
            context.deleteDatabase("sqlite-vec-prune-missing-test.db")
        }
    }

    private fun openHelper(
        context: Context,
        name: String,
    ): SupportSQLiteOpenHelper {
        val configuration =
            SupportSQLiteOpenHelper.Configuration
                .builder(context)
                .name(name)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(1) {
                        override fun onCreate(db: SupportSQLiteDatabase) = Unit

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                ).build()
        return FrameworkSQLiteOpenHelperFactory().create(configuration)
    }

    private fun idsIn(
        db: SupportSQLiteDatabase,
        table: String,
    ): List<String> {
        val ids = mutableListOf<String>()
        db.query("SELECT id FROM $table ORDER BY id").use {
            while (it.moveToNext()) {
                ids.add(it.getString(0))
            }
        }
        return ids
    }

    private fun writeZipEntry(
        zipFile: File,
        entryName: String,
        bytes: ByteArray,
    ) {
        ZipOutputStream(zipFile.outputStream()).use { output ->
            output.putNextEntry(ZipEntry(entryName))
            output.write(bytes)
            output.closeEntry()
        }
    }
}
