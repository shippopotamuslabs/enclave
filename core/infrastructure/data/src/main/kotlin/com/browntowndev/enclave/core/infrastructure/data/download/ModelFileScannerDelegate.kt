package com.browntowndev.enclave.core.infrastructure.data.download
import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.ModelConfig
import java.io.File

internal const val MODEL_FILE_SCANNER_TAG = "ModelFileScanner"

internal class ModelFileScannerDelegate(
    private val externalFilesDirectory: ExternalFilesDirectoryPort,
    private val logger: LoggingPort,
) {
    fun modelsDirectory(): File = File(externalFilesDirectory.externalFilesDir()?.raw, ModelConfig.MODELS_DIR)

    fun isSafeChildOf(
        child: File,
        parent: File,
    ): Boolean {
        val childCanonical = child.canonicalPath
        val parentCanonical = parent.canonicalPath + File.separator
        return childCanonical.startsWith(parentCanonical)
    }

    fun getSafeFile(
        parentDir: File,
        filename: String,
    ): File {
        if (filename.isBlank()) {
            throw SecurityException("Filename must not be blank")
        }
        val safeName = File(filename).name
        val resolvedFile = File(parentDir, safeName)
        if (!isSafeChildOf(resolvedFile, parentDir)) {
            throw SecurityException("Resolved path escapes target directory: $filename")
        }
        return resolvedFile
    }

    fun deleteArtifactFileSet(
        modelsDir: File,
        localFileName: String,
        quietTempDeletion: Boolean = false,
    ) {
        deleteFileWithWarning(modelsDir = modelsDir, fileName = localFileName, failureLabel = "model file")
        deleteFileWithWarning(
            modelsDir = modelsDir,
            fileName = "$localFileName${ModelConfig.TEMP_EXTENSION}",
            failureLabel = "temp file",
            quiet = quietTempDeletion,
        )
        deleteMetaFileQuietly(modelsDir = modelsDir, localFileName = localFileName)
    }

    fun deleteFileWithWarning(
        modelsDir: File,
        fileName: String,
        failureLabel: String,
        quiet: Boolean = false,
    ) {
        val file = getSafeFile(modelsDir, fileName)
        if (!file.exists()) return
        val deleted = file.delete()
        if (!deleted && !quiet) {
            logger.warning(MODEL_FILE_SCANNER_TAG, "Failed to delete $failureLabel: ${file.absolutePath}")
        }
    }

    fun deleteMetaFileQuietly(
        modelsDir: File,
        localFileName: String,
    ) {
        val metaFile = getSafeFile(modelsDir, "$localFileName${ModelConfig.TEMP_META_EXTENSION}")
        if (metaFile.exists()) {
            metaFile.delete()
        }
    }
}
