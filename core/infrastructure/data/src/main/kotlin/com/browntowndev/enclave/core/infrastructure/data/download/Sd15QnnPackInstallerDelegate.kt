package com.browntowndev.enclave.core.infrastructure.data.download
import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.application.port.download.QnnPackInstallProgressListener
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

internal class ZipExtractionProgress(
    var extractedBytes: Long = 0L,
    var lastReportedBytes: Long = 0L,
)

internal const val SD15_QNN_PACK_TAG = "Sd15QnnPackInstaller"

internal const val PROGRESS_REPORT_INTERVAL_BYTES = 8 * 1024 * 1024L

internal const val COPY_BUFFER_BYTES = 1 * 1024 * 1024

internal class Sd15QnnPackInstallerDelegate(
    private val externalFilesDirectory: ExternalFilesDirectoryPort,
    private val logger: LoggingPort,
    private val manifestStore: QnnPackManifestStore,
) {
    /** Total/listener/state threaded through zip entry writes (ENC-936 grouping). */
    internal class ZipWriteProgress(
        val totalBytes: Long,
        val progressListener: QnnPackInstallProgressListener?,
        val progress: ZipExtractionProgress,
    )

    // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    suspend fun installQnnPack(
        metadata: LocalModelMetadata,
        packSubdir: String,
        @Suppress("UNUSED_PARAMETER") variantLookup: (String) -> Any?,
        label: String,
        progressListener: QnnPackInstallProgressListener?,
        artifactsPresent: (File) -> Boolean,
    ): Boolean {
        val modelsDir = File(externalFilesDirectory.externalFilesDir()?.raw, ModelConfig.MODELS_DIR)
        val packDir = File(modelsDir, packSubdir)
        if (artifactsPresent(packDir) && manifestStore.verifyPack(packSubdir, metadata.sha256, packDir)) {
            logger.debug(SD15_QNN_PACK_TAG, "$label QNN pack already present and verified at ${packDir.absolutePath}")
            deleteZipIfPresent(modelsDir, metadata.localFileName)
            progressListener?.onProgress(metadata.sizeInBytes, metadata.sizeInBytes)
            return true
        }
        val zipFile = File(modelsDir, metadata.localFileName)
        if (!zipFile.isFile) {
            logger.warning(SD15_QNN_PACK_TAG, "$label QNN pack zip missing: ${zipFile.absolutePath}")
            return false
        }
        val zipSha256 = zipFile.sha256Hex()
        if (!zipSha256.equals(metadata.sha256, ignoreCase = true)) {
            logger.warning(SD15_QNN_PACK_TAG, "$label QNN pack zip hash mismatch: expected=${metadata.sha256} actual=$zipSha256")
            return false
        }
        val totalBytes = estimateUncompressedZipBytes(zipFile).coerceAtLeast(zipFile.length())
        val extracted =
            suspendRunCatching {
                extractZipToPackDir(
                    zipFile = zipFile,
                    packDir = packDir,
                    totalBytes = totalBytes,
                    progressListener = progressListener,
                )
            }.onFailure { error ->
                logger.error(SD15_QNN_PACK_TAG, "Failed to extract $label QNN pack: ${error.message}", error)
            }.isSuccess
        if (!extracted) {
            return false
        }
        val ready = artifactsPresent(packDir)
        if (ready) {
            manifestStore.writeManifest(packSubdir, metadata.sha256, packDir)
            deleteZipIfPresent(modelsDir, metadata.localFileName)
            logger.info(SD15_QNN_PACK_TAG, "Installed $label QNN pack to ${packDir.absolutePath}")
            progressListener?.onProgress(totalBytes, totalBytes)
        } else {
            logger.error(SD15_QNN_PACK_TAG, "$label QNN pack extract incomplete under ${packDir.absolutePath}")
        }
        return ready
    }

    suspend fun extractZipToPackDir(
        zipFile: File,
        packDir: File,
        totalBytes: Long,
        progressListener: QnnPackInstallProgressListener?,
    ) {
        val staging = File(packDir.parentFile, "${packDir.name}.extracting")
        if (staging.exists()) {
            staging.deleteRecursively()
        }
        staging.mkdirs()
        zipFile.inputStream().buffered().use { input ->
            unzipToDirectory(
                input = input,
                targetDir = staging,
                totalBytes = totalBytes,
                progressListener = progressListener,
            )
        }
        val source = flattenSingleRootDirectory(staging)
        if (packDir.exists()) {
            packDir.deleteRecursively()
        }
        packDir.parentFile?.mkdirs()
        if (!source.renameTo(packDir)) {
            source.copyRecursively(packDir, overwrite = true)
            source.deleteRecursively()
        }
        staging.deleteRecursively()
    }

    fun flattenSingleRootDirectory(dir: File): File {
        val children = dir.listFiles()?.filter { it.name != "__MACOSX" }.orEmpty()
        if (children.size == 1 && children[0].isDirectory) {
            return children[0]
        }
        return dir
    }

    suspend fun unzipToDirectory(
        input: InputStream,
        targetDir: File,
        totalBytes: Long,
        progressListener: QnnPackInstallProgressListener?,
    ) {
        val progress = ZipExtractionProgress()
        val writeProgress =
            ZipWriteProgress(
                totalBytes = totalBytes,
                progressListener = progressListener,
                progress = progress,
            )
        ZipInputStream(input).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            while (entry != null) {
                writeZipEntry(zip, targetDir, entry, writeProgress)
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        progressListener?.onProgress(progress.extractedBytes.coerceAtMost(totalBytes), totalBytes)
    }

    suspend fun writeZipEntry(
        zip: ZipInputStream,
        targetDir: File,
        entry: ZipEntry,
        writeProgress: ZipWriteProgress,
    ) {
        val outFile = resolveZipEntry(targetDir, entry)
        if (entry.isDirectory) {
            outFile.mkdirs()
            return
        }
        outFile.parentFile?.mkdirs()
        outFile.outputStream().buffered().use { out ->
            copyZipEntryBytes(zip, out, writeProgress.totalBytes, writeProgress.progressListener, writeProgress.progress)
        }
    }

    suspend fun copyZipEntryBytes(
        zip: ZipInputStream,
        out: OutputStream,
        totalBytes: Long,
        progressListener: QnnPackInstallProgressListener?,
        progress: ZipExtractionProgress,
    ) {
        // Copy in chunks so a single large entry (e.g. multi-GB unet.bin)
        // reports incremental progress instead of jumping at entry boundaries.
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = zip.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            progress.extractedBytes += read
            reportExtractionProgress(progressListener, progress, totalBytes)
        }
    }

    suspend fun reportExtractionProgress(
        progressListener: QnnPackInstallProgressListener?,
        progress: ZipExtractionProgress,
        totalBytes: Long,
    ) {
        if (progressListener == null) return
        if (progress.extractedBytes - progress.lastReportedBytes < PROGRESS_REPORT_INTERVAL_BYTES) return
        progressListener.onProgress(progress.extractedBytes.coerceAtMost(totalBytes), totalBytes)
        progress.lastReportedBytes = progress.extractedBytes
    }

    fun estimateUncompressedZipBytes(zipFile: File): Long =
        runCatching {
            ZipFile(zipFile).use { zip ->
                zip.entries().asSequence().sumOf { entry -> entry.size.coerceAtLeast(0L) }
            }
        }.getOrDefault(zipFile.length())

    fun resolveZipEntry(
        targetDir: File,
        entry: ZipEntry,
    ): File {
        val outFile = File(targetDir, entry.name)
        val targetCanonical = targetDir.canonicalPath + File.separator
        val outCanonical = outFile.canonicalPath
        require(outCanonical.startsWith(targetCanonical)) {
            "Zip entry escapes target directory: ${entry.name}"
        }
        return outFile
    }

    fun deleteZipIfPresent(
        modelsDir: File,
        localZipFileName: String,
    ) {
        val zip = File(modelsDir, localZipFileName)
        if (zip.isFile) {
            zip.delete()
        }
    }
}
