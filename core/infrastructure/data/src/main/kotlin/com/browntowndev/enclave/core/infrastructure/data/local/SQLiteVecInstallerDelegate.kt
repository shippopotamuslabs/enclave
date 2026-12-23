package com.browntowndev.enclave.core.infrastructure.data.local
import androidx.sqlite.db.SupportSQLiteDatabase
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import java.io.File
import java.util.zip.ZipFile

internal class SQLiteVecInstallerDelegate(
    private val TAG: String,
    private val SQLITE_VEC_LIBRARY_FILE_NAME: String,
) {
    internal data class ApkLibrary(
        val apkSourceFile: File,
        val entryName: String,
        val size: Long,
    )

    fun pruneOrphanedEmbeddings(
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

    fun tableExists(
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

    fun extractLibrary(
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

    fun findApkLibrary(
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

    fun findLibraryInZip(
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
}
