package com.browntowndev.enclave.application.port.download

import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import com.browntowndev.enclave.domain.model.download.ModelFileName

interface FileDownloaderPort {
    /**
     * Configuration for file download with integrity verification.
     */
    data class FileDownloadConfig(
        val filename: ModelFileName,
        val expectedSha256: String,
        val expectedSizeBytes: Long,
    )

    /**
     * Callback interface for download progress updates.
     */
    interface ProgressCallback {
        /**
         * Called periodically during download to report progress.
         *
         * @param bytesDownloaded Number of bytes downloaded so far
         * @param totalBytes Total expected bytes (may be 0 if unknown)
         */
        fun onProgress(
            bytesDownloaded: Long,
            totalBytes: Long,
        )
    }

    /**
     * Result of a download operation containing metadata about the download.
     */
    data class DownloadResult(
        val filePath: DownloadedModelPath,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val isResumed: Boolean,
    )

    /**
     * Download a file from the given URL to the target directory.
     * Supports resumable downloads via Range headers.
     *
     * @param config The download configuration with filename and integrity info
     * @param downloadUrl The computed download URL
     * @param targetDir The target directory for the download
     * @param existingBytes Bytes already downloaded (for resume support)
     * @param progressCallback Optional callback for progress updates during download
     * @return DownloadResult with download metadata
     */
    suspend fun downloadFile(
        config: FileDownloadConfig,
        downloadUrl: String,
        targetDir: ModelDownloadDir,
        existingBytes: Long = 0,
        progressCallback: ProgressCallback? = null,
    ): DownloadResult

    /**
     * True when the completed target file for [filename] exists on disk
     * with exactly [expectedSizeBytes] bytes (ENC-521).
     */
    fun isDownloadCompleteOnDisk(
        targetDir: ModelDownloadDir,
        filename: ModelFileName,
        expectedSizeBytes: Long,
    ): Boolean

    /** True when a completed target file for [filename] exists on disk (ENC-521). */
    fun downloadedFileExists(
        targetDir: ModelDownloadDir,
        filename: ModelFileName,
    ): Boolean

    /**
     * Truncates any partial temp download to its meta-committed resume
     * offset and returns that offset (0 when no temp file/meta exists)
     * (ENC-521). Resume bookkeeping stays inside the adapter.
     */
    fun prepareResumeOffset(
        targetDir: ModelDownloadDir,
        filename: ModelFileName,
    ): Long

    /**
     * Get the file size from the server without downloading.
     *
     * @param url The URL to check
     * @return The file size in bytes, or null if unknown
     */
    suspend fun getServerFileSize(url: String): Long?
}
