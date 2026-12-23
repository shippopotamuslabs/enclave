package com.browntowndev.enclave.core.infrastructure.data.local

import android.content.Context
import android.os.Build
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory.ConfigurationOptions
import io.requery.android.database.sqlite.SQLiteCustomExtension
import io.requery.android.database.sqlite.SQLiteDatabaseConfiguration
import java.io.File
import java.util.zip.ZipFile

internal object SQLiteVecInstaller {
    private const val TAG = "SQLiteVecInstaller"
    private const val SQLITE_VEC_LIBRARY_NAME = "libsqlite_vec"
    private const val SQLITE_VEC_LIBRARY_FILE_NAME = "$SQLITE_VEC_LIBRARY_NAME.so"
    internal const val SQLITE_VEC_ENTRY_POINT = "sqlite3_vec_init"

    fun createOpenHelperFactory(context: Context): SupportSQLiteOpenHelper.Factory {
        val extensionPath = sqliteVecExtensionPath(context)
        return RequerySQLiteOpenHelperFactory(
            listOf(
                object : ConfigurationOptions {
                    override fun apply(configuration: SQLiteDatabaseConfiguration): SQLiteDatabaseConfiguration =
                        configureSQLiteVecExtension(configuration, extensionPath)
                },
            ),
        )
    }

    fun createEmbeddingTable(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS document_embeddings
            USING vec0(
                id TEXT PRIMARY KEY,
                vector float[384]
            )
            """.trimIndent(),
        )
    }

    fun createMemoryEmbeddingTable(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS memory_embeddings
            USING vec0(
                id TEXT PRIMARY KEY,
                vector float[384]
            )
            """.trimIndent(),
        )
    }

    fun createArtifactBlockEmbeddingTable(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS artifact_block_embeddings
            USING vec0(
                id TEXT PRIMARY KEY,
                vector float[384]
            )
            """.trimIndent(),
        )
    }

    /**
     * Deletes vec0 rows whose parent row is gone (ENC-649).
     *
     * `document_embeddings.id` is a message id (parent `message`) and
     * `memory_embeddings.id` is a memory id (parent `memories`); rows left
     * behind when a parent was deleted outside the embedding delete call
     * sites would otherwise linger forever. `artifact_block_embeddings` is
     * deliberately not pruned here: its ids have the form
     * `<artifactId>_<block...>` (see the LIKE prefix search in
     * SearchArtifactToolExecutor), so there is no single-row parent to
     * check, and its existing delete call sites manage it.
     *
     * Failures are logged and swallowed per table: embeddings are
     * regenerable, so a prune bug must never brick database open.
     */
    fun pruneOrphanedEmbeddings(
        db: SupportSQLiteDatabase,
        loggingPort: LocalLoggingPort,
    ) {
        pruneOrphanedEmbeddings(db, "document_embeddings", "message", loggingPort)
        pruneOrphanedEmbeddings(db, "memory_embeddings", "memories", loggingPort)
    }

    private fun pruneOrphanedEmbeddings(
        db: SupportSQLiteDatabase,
        embeddingTable: String,
        parentTable: String,
        loggingPort: LocalLoggingPort,
    ) {
        try {
            if (!tableExists(db, embeddingTable) || !tableExists(db, parentTable)) {
                return
            }
            db.execSQL(
                "DELETE FROM $embeddingTable WHERE id NOT IN (SELECT id FROM $parentTable)",
            )
        } catch (e: Exception) {
            loggingPort.warning(TAG, "Failed to prune orphaned rows from $embeddingTable", e)
        }
    }

    private fun tableExists(
        db: SupportSQLiteDatabase,
        tableName: String,
    ): Boolean {
        val cursor =
            db.query(
                "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
                arrayOf(tableName),
            )
        return cursor.use { it.count > 0 }
    }

    internal fun sqliteVecExtensionPath(context: Context): String {
        val nativeLibrary = File(context.applicationInfo.nativeLibraryDir, SQLITE_VEC_LIBRARY_FILE_NAME)
        if (nativeLibrary.exists()) {
            return nativeLibrary.absolutePath.removeSuffix(".so")
        }
        return installSQLiteVecExtension(
            apkSourceFiles =
                buildList {
                    add(File(context.applicationInfo.sourceDir))
                    context.applicationInfo.splitSourceDirs
                        ?.map(::File)
                        ?.let(::addAll)
                },
            outputDirectory = context.noBackupFilesDir,
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
        )
    }

    internal fun configureSQLiteVecExtension(
        configuration: SQLiteDatabaseConfiguration,
        extensionPath: String,
    ): SQLiteDatabaseConfiguration {
        configuration.customExtensions.add(
            SQLiteCustomExtension(
                extensionPath,
                SQLITE_VEC_ENTRY_POINT,
            ),
        )
        return configuration
    }

    internal fun installSQLiteVecExtension(
        apkSourceFiles: List<File>,
        outputDirectory: File,
        supportedAbis: List<String>,
    ): String {
        val extractedLibrary = File(outputDirectory, SQLITE_VEC_LIBRARY_FILE_NAME)
        val apkLibrary = findApkLibrary(apkSourceFiles, supportedAbis)
        if (!extractedLibrary.exists() || extractedLibrary.length() != apkLibrary.size) {
            outputDirectory.mkdirs()
            extractLibrary(apkLibrary, extractedLibrary)
            extractedLibrary.setReadable(true, false)
            extractedLibrary.setExecutable(true, false)
        }
        return extractedLibrary.absolutePath.removeSuffix(".so")
    }

    private fun extractLibrary(
        apkLibrary: ApkLibrary,
        extractedLibrary: File,
    ) {
        ZipFile(apkLibrary.apkSourceFile).use { zipFile ->
            zipFile.getInputStream(zipFile.getEntry(apkLibrary.entryName)).use { input ->
                extractedLibrary.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        }
    }

    private fun findApkLibrary(
        apkSourceFiles: List<File>,
        supportedAbis: List<String>,
    ): ApkLibrary {
        val candidateEntries = supportedAbis.map { abi -> "lib/$abi/$SQLITE_VEC_LIBRARY_FILE_NAME" }
        val found =
            apkSourceFiles
                .filter(File::exists)
                .firstNotNullOfOrNull { apkSourceFile ->
                    ZipFile(apkSourceFile).use { zipFile ->
                        findLibraryInZip(zipFile, apkSourceFile, candidateEntries)
                    }
                }
        return found ?: throw IllegalStateException("Unable to find $SQLITE_VEC_LIBRARY_FILE_NAME in installed APK sources")
    }

    private fun findLibraryInZip(
        zipFile: ZipFile,
        apkSourceFile: File,
        candidateEntries: List<String>,
    ): ApkLibrary? {
        for (entryName in candidateEntries) {
            val entry = zipFile.getEntry(entryName)
            if (entry != null) {
                return ApkLibrary(
                    apkSourceFile = apkSourceFile,
                    entryName = entryName,
                    size = entry.size,
                )
            }
        }
        return null
    }

    private data class ApkLibrary(
        val apkSourceFile: File,
        val entryName: String,
        val size: Long,
    )
}
