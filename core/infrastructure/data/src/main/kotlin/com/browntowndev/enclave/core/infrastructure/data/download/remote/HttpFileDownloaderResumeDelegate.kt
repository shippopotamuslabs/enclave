package com.browntowndev.enclave.core.infrastructure.data.download.remote
import com.browntowndev.enclave.application.port.download.FileDownloaderPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.error.FileDownloadException
import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.security.MessageDigest

internal class HttpFileDownloaderResumeDelegate(
    private val logger: LoggingPort,
    private val downloadWithRetry: suspend (
        Request,
        FileDownloaderPort.FileDownloadConfig,
        File,
        FileDownloaderPort.ProgressCallback?,
    ) -> FileDownloaderPort.DownloadResult,
) {
    internal data class ContentRange(
        val start: Long,
        val end: Long,
        val total: Long?,
    )

    suspend fun restartResultIfResumeInvalid(
        initialResponse: Response,
        existingBytes: Long,
        config: FileDownloaderPort.FileDownloadConfig,
        target: ResumeRestartTarget,
        progressCallback: FileDownloaderPort.ProgressCallback?,
    ): FileDownloaderPort.DownloadResult? {
        if (initialResponse.code == HTTP_RANGE_NOT_SATISFIABLE) {
            initialResponse.close()
            return restartFromScratch(
                reason = "HTTP 416 for ${target.filename}: Range not satisfiable. Deleting temp files and restarting.",
                requestUrl = target.requestUrl,
                config = config,
                paths = target.paths,
                progressCallback = progressCallback,
            )
        }
        if (initialResponse.code == HTTP_PARTIAL_CONTENT && existingBytes > 0) {
            // A 206 only resumes safely when the server honored our exact
            // range. Appending a body served from a different offset (or
            // for a different total) splices corrupt bytes into the temp
            // file and guarantees an SHA-256 mismatch (ENC-837).
            val contentRange = initialResponse.header("Content-Range")
            if (!isValidResumeContentRange(contentRange, existingBytes, config.expectedSizeBytes)) {
                initialResponse.close()
                return restartFromScratch(
                    reason =
                        "HTTP 206 Content-Range mismatch for ${target.filename}: Content-Range='$contentRange', " +
                            "requested=$existingBytes/${config.expectedSizeBytes}. " +
                            "Deleting temp files and restarting.",
                    requestUrl = target.requestUrl,
                    config = config,
                    paths = target.paths,
                    progressCallback = progressCallback,
                )
            }
        }
        return null
    }

    suspend fun restartFromScratch(
        reason: String,
        requestUrl: HttpUrl,
        config: FileDownloaderPort.FileDownloadConfig,
        paths: DownloadSecurity.DownloadPaths,
        progressCallback: FileDownloaderPort.ProgressCallback?,
    ): FileDownloaderPort.DownloadResult {
        logger.warning(TAG, reason)
        paths.tempFile.delete()
        paths.metaFile.delete()
        val retryRequest =
            Request
                .Builder()
                .url(requestUrl)
                .build()
        val targetDir = requireNotNull(paths.targetFile.parentFile) { "Target file has no parent directory" }
        return downloadWithRetry(retryRequest, config, targetDir, progressCallback)
    }

    fun requireSuccessfulResponse(
        response: Response,
        filename: String,
        failureLabel: String,
    ) {
        if (!response.isSuccessful) {
            val errorMsg = "HTTP ${response.code}: ${response.message}"
            logger.error(TAG, "$failureLabel for $filename: $errorMsg")
            throw FileDownloadException(errorMsg)
        }
    }

    fun actualExistingBytesAfterRangeCheck(
        isResuming: Boolean,
        existingBytes: Long,
        tempFile: File,
        metaFile: File,
        filename: String,
    ): Long {
        if (existingBytes > 0 && !isResuming) {
            logger.warning(
                TAG,
                "Server ignored Range header for $filename; restarting download from scratch.",
            )
            tempFile.delete()
            metaFile.delete()
        }
        return if (isResuming) existingBytes else 0L
    }

    fun resolveActualTotalSize(
        response: Response,
        config: FileDownloaderPort.FileDownloadConfig,
    ): Long {
        val serverContentLength = response.header("Content-Length")?.toLongOrNull()
        val contentRangeTotal = parseContentRange(response.header("Content-Range"))?.total
        return contentRangeTotal ?: serverContentLength ?: config.expectedSizeBytes
    }

    fun seedDigestForResume(
        tempFile: File,
        isResuming: Boolean,
        resumeBytes: Long,
        digest: MessageDigest,
    ) {
        if (!isResuming || resumeBytes <= 0 || !tempFile.exists()) return
        tempFile.inputStream().use { fis ->
            val buffer = ByteArray(8192)
            var bytesRead: Int
            var totalRead = 0L
            while (totalRead < resumeBytes) {
                val toRead = minOf(buffer.size.toLong(), resumeBytes - totalRead).toInt()
                bytesRead = fis.read(buffer, 0, toRead)
                if (bytesRead == -1) break
                digest.update(buffer, 0, bytesRead)
                totalRead += bytesRead
            }
        }
    }

    fun parseContentRange(header: String?): ContentRange? {
        val match = CONTENT_RANGE_REGEX.matchEntire(header?.trim().orEmpty()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val totalToken = match.groupValues[3]
        val total = if (totalToken == "*") null else totalToken.toLongOrNull()
        return if (end < start || (totalToken != "*" && total == null)) {
            null
        } else {
            ContentRange(start = start, end = end, total = total)
        }
    }

    fun isValidResumeContentRange(
        contentRange: String?,
        expectedStart: Long,
        expectedSizeBytes: Long,
    ): Boolean {
        val parsed = parseContentRange(contentRange) ?: return false
        if (parsed.start != expectedStart) {
            return false
        }
        return parsed.total == null || parsed.total == expectedSizeBytes
    }

    fun openWriteChannel(
        tempFile: File,
        isResuming: Boolean,
    ): FileChannel =
        if (isResuming) {
            FileChannel.open(
                tempFile.toPath(),
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                StandardOpenOption.APPEND,
            )
        } else {
            tempFile.delete()
            FileChannel.open(
                tempFile.toPath(),
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING,
            )
        }
}
