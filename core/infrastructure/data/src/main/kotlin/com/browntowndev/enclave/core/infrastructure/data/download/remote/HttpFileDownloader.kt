package com.browntowndev.enclave.core.infrastructure.data.download.remote

import com.browntowndev.enclave.application.port.download.FileDownloaderPort
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadMetaFile
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.error.FileDownloadException
import com.browntowndev.enclave.domain.util.toLowercaseHex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.security.DigestInputStream
import java.security.MessageDigest
import javax.inject.Inject

class HttpFileDownloader
    @Inject
    constructor(
        private val okHttpClient: OkHttpClient,
        private val logger: LoggingPort,
    ) : FileDownloaderPort {
        companion object {
            private const val TAG = "HttpFileDownloader"

            // Sync to disk every 64MB to balance durability with download performance.
            // Per-chunk fsync (every 8KB) caused 20-30x slowdown due to blocking I/O.
            private const val SYNC_INTERVAL_BYTES = 64L * 1024 * 1024
            private const val HTTP_RANGE_NOT_SATISFIABLE = 416
            private const val HTTP_PARTIAL_CONTENT = 206
            private const val MAX_REDIRECTS = 5
            private val CONTENT_RANGE_REGEX =
                Regex("""^bytes\s+(\d+)-(\d+)/(\d+|\*)$""", RegexOption.IGNORE_CASE)
        }

        override suspend fun downloadFile(
            config: FileDownloaderPort.FileDownloadConfig,
            downloadUrl: String,
            targetDirPath: String,
            existingBytes: Long,
            progressCallback: FileDownloaderPort.ProgressCallback?,
        ): FileDownloaderPort.DownloadResult =
            try {
                downloadFileInternal(config, downloadUrl, targetDirPath, existingBytes, progressCallback)
            } catch (e: FileDownloadException) {
                throw e
            } catch (e: IOException) {
                throw FileDownloadException(e.message, e)
            }

        private suspend fun downloadFileInternal(
            config: FileDownloaderPort.FileDownloadConfig,
            downloadUrl: String,
            targetDirPath: String,
            existingBytes: Long,
            progressCallback: FileDownloaderPort.ProgressCallback?,
        ): FileDownloaderPort.DownloadResult =
            withContext(Dispatchers.IO) {
                val targetDir = File(targetDirPath)
                // Log model info for debugging
                logger.info(
                    TAG,
                    "[DOWNLOAD_START] url=$downloadUrl, sizeBytes=${config.expectedSizeBytes}, " +
                        "existingBytes=$existingBytes filename=${config.filename}",
                )

                val requestUrl = DownloadSecurity.requireTrustedDownloadUrl(downloadUrl)
                val filename = DownloadSecurity.requireSafeFileName(config.filename)
                val downloadPaths = DownloadSecurity.resolveDownloadPaths(targetDir, filename)
                val targetFile = downloadPaths.targetFile
                val tempFile = downloadPaths.tempFile
                val metaFile = downloadPaths.metaFile

                DownloadMetaFile.write(
                    metaFile = metaFile,
                    expectedSizeBytes = config.expectedSizeBytes,
                    expectedSha256 = config.expectedSha256,
                    committedOffset = existingBytes,
                )

                val request = buildDownloadRequest(requestUrl, existingBytes)

                val initialResponse = executeWithTrustedRedirects(request)
                restartResultIfResumeInvalid(
                    initialResponse = initialResponse,
                    existingBytes = existingBytes,
                    config = config,
                    requestUrl = requestUrl,
                    paths = downloadPaths,
                    filename = filename,
                    progressCallback = progressCallback,
                )?.let { return@withContext it }

                initialResponse.use { response ->
                    requireTrustedFinalResponse(request, response)
                    requireSuccessfulResponse(response, filename, "Download failed")

                    val isResuming = response.code == HTTP_PARTIAL_CONTENT
                    val actualExistingBytes =
                        actualExistingBytesAfterRangeCheck(
                            isResuming = isResuming,
                            existingBytes = existingBytes,
                            tempFile = tempFile,
                            metaFile = metaFile,
                            filename = filename,
                        )

                    val body =
                        response.body ?: run {
                            logger.error(TAG, "Download failed for $filename: Empty response body")
                            throw FileDownloadException("Empty response body")
                        }

                    // Use Content-Length when no resume (existingBytes == 0)
                    // Use Content-Range total when resuming (existingBytes > 0)
                    val serverContentLength = response.header("Content-Length")?.toLongOrNull()
                    val contentRangeTotal = parseContentRange(response.header("Content-Range"))?.total

                    val actualTotalSize = contentRangeTotal ?: serverContentLength ?: config.expectedSizeBytes
                    logger.info(TAG, "[SIZE] Server Content-Length: $serverContentLength bytes")
                    logger.info(TAG, "[SIZE] Using $actualTotalSize bytes for progress")

                    var totalBytesRead = actualExistingBytes

                    val digest = MessageDigest.getInstance("SHA-256")

                    // If resuming, seed the digest with existing bytes from the temp file
                    seedDigestForResume(
                        tempFile = tempFile,
                        isResuming = isResuming,
                        resumeBytes = actualExistingBytes,
                        digest = digest,
                    )

                    val channel = openWriteChannel(tempFile, isResuming)

                    totalBytesRead =
                        streamBodyToTempFile(
                            body = body,
                            digest = digest,
                            channel = channel,
                            metaFile = metaFile,
                            startingBytes = actualExistingBytes,
                            progressTotal = actualTotalSize.coerceAtLeast(config.expectedSizeBytes),
                            progressCallback = progressCallback,
                        )

                    // Ensure we don't proceed to hash verification or rename if cancelled
                    ensureActive()

                    verifyDownloadedFile(
                        digest = digest,
                        config = config,
                        tempFile = tempFile,
                        metaFile = metaFile,
                        totalBytesRead = totalBytesRead,
                        sizeMismatchSubject = "Download failed",
                    )
                    renameTempToTarget(
                        tempFile = tempFile,
                        targetFile = targetFile,
                        metaFile = metaFile,
                        configFileName = config.filename,
                    )

                    FileDownloaderPort.DownloadResult(
                        filePath = targetFile.absolutePath,
                        bytesDownloaded = totalBytesRead,
                        totalBytes = actualTotalSize.coerceAtLeast(config.expectedSizeBytes),
                        isResumed = isResuming,
                    )
                }
            }

        private suspend fun downloadWithRetry(
            request: Request,
            config: FileDownloaderPort.FileDownloadConfig,
            targetDir: File,
            progressCallback: FileDownloaderPort.ProgressCallback?,
        ): FileDownloaderPort.DownloadResult =
            withContext(Dispatchers.IO) {
                val filename = DownloadSecurity.requireSafeFileName(config.filename)
                val downloadPaths = DownloadSecurity.resolveDownloadPaths(targetDir, filename)
                val targetFile = downloadPaths.targetFile
                val tempFile = downloadPaths.tempFile
                val metaFile = downloadPaths.metaFile

                DownloadMetaFile.write(
                    metaFile = metaFile,
                    expectedSizeBytes = config.expectedSizeBytes,
                    expectedSha256 = config.expectedSha256,
                    committedOffset = 0L,
                )

                executeWithTrustedRedirects(request).use { response ->
                    requireSuccessfulResponse(response, filename, "Download retry failed")

                    val body =
                        response.body ?: run {
                            logger.error(TAG, "Download retry failed for $filename: Empty response body")
                            throw FileDownloadException("Empty response body")
                        }

                    val actualTotalSize = resolveActualTotalSize(response, config)
                    logger.info(TAG, "[SIZE] Non-resume path - Using: $actualTotalSize")

                    val digest = MessageDigest.getInstance("SHA-256")

                    val channel = openWriteChannel(tempFile, isResuming = false)

                    val totalBytesRead =
                        streamBodyToTempFile(
                            body = body,
                            digest = digest,
                            channel = channel,
                            metaFile = metaFile,
                            startingBytes = 0L,
                            progressTotal = actualTotalSize,
                            progressCallback = progressCallback,
                        )

                    // Ensure we don't proceed to hash verification or rename if cancelled
                    ensureActive()

                    verifyDownloadedFile(
                        digest = digest,
                        config = config,
                        tempFile = tempFile,
                        metaFile = metaFile,
                        totalBytesRead = totalBytesRead,
                        sizeMismatchSubject = "Download retry failed",
                    )
                    renameTempToTarget(
                        tempFile = tempFile,
                        targetFile = targetFile,
                        metaFile = metaFile,
                        configFileName = config.filename,
                    )

                    FileDownloaderPort.DownloadResult(
                        filePath = targetFile.absolutePath,
                        bytesDownloaded = totalBytesRead,
                        totalBytes = actualTotalSize.coerceAtLeast(config.expectedSizeBytes),
                        isResumed = false,
                    )
                }
            }

        private fun executeWithTrustedRedirects(initialRequest: Request): Response {
            var currentRequest = initialRequest
            val rangeHeader = initialRequest.header("Range")
            var hop = 0
            while (hop <= MAX_REDIRECTS) {
                val response = okHttpClient.newCall(currentRequest).execute()
                if (!response.isRedirect) {
                    requireTrustedFinalResponse(initialRequest, response)
                    return response
                }
                currentRequest =
                    nextRedirectRequest(
                        response = response,
                        initialRequest = initialRequest,
                        currentRequest = currentRequest,
                        rangeHeader = rangeHeader,
                        hop = hop,
                    )
                hop++
            }
            error("Unreachable redirect loop termination")
        }

        private fun requireTrustedFinalResponse(
            initialRequest: Request,
            response: Response,
        ) {
            if (response.priorResponse?.isRedirect == true) {
                DownloadSecurity.requireTrustedRedirect(initialRequest.url, response.request.url)
            }
        }

        private fun nextRedirectRequest(
            response: Response,
            initialRequest: Request,
            currentRequest: Request,
            rangeHeader: String?,
            hop: Int,
        ): Request {
            val location = response.header("Location")
            val code = response.code
            response.close()
            if (location.isNullOrBlank() || hop >= MAX_REDIRECTS) {
                val reason =
                    if (location.isNullOrBlank()) {
                        "Redirect response HTTP $code missing Location header"
                    } else {
                        "Too many redirects while downloading ${initialRequest.url}"
                    }
                throw FileDownloadException(reason)
            }
            val nextUrl =
                currentRequest.url.resolve(location)
                    ?: throw SecurityException("Invalid redirect target: $location")
            DownloadSecurity.requireTrustedRedirect(initialRequest.url, nextUrl)
            return Request
                .Builder()
                .url(nextUrl)
                .method(initialRequest.method, initialRequest.body)
                .apply {
                    if (rangeHeader != null) {
                        addHeader("Range", rangeHeader)
                    }
                }.build()
        }

        private fun buildDownloadRequest(
            requestUrl: HttpUrl,
            existingBytes: Long,
        ): Request =
            Request
                .Builder()
                .url(requestUrl)
                .apply {
                    if (existingBytes > 0) {
                        addHeader("Range", "bytes=$existingBytes-")
                    }
                }.build()

        private suspend fun restartResultIfResumeInvalid(
            initialResponse: Response,
            existingBytes: Long,
            config: FileDownloaderPort.FileDownloadConfig,
            requestUrl: HttpUrl,
            paths: DownloadSecurity.DownloadPaths,
            filename: String,
            progressCallback: FileDownloaderPort.ProgressCallback?,
        ): FileDownloaderPort.DownloadResult? {
            if (initialResponse.code == HTTP_RANGE_NOT_SATISFIABLE) {
                initialResponse.close()
                return restartFromScratch(
                    reason = "HTTP 416 for $filename: Range not satisfiable. Deleting temp files and restarting.",
                    requestUrl = requestUrl,
                    config = config,
                    paths = paths,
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
                        reason = "HTTP 206 Content-Range mismatch for $filename: Content-Range='$contentRange', " +
                            "requested=$existingBytes/${config.expectedSizeBytes}. " +
                            "Deleting temp files and restarting.",
                        requestUrl = requestUrl,
                        config = config,
                        paths = paths,
                        progressCallback = progressCallback,
                    )
                }
            }
            return null
        }

        private fun requireSuccessfulResponse(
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

        private fun actualExistingBytesAfterRangeCheck(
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

        private fun resolveActualTotalSize(
            response: Response,
            config: FileDownloaderPort.FileDownloadConfig,
        ): Long {
            val serverContentLength = response.header("Content-Length")?.toLongOrNull()
            val contentRangeTotal = parseContentRange(response.header("Content-Range"))?.total
            return contentRangeTotal ?: serverContentLength ?: config.expectedSizeBytes
        }

        private fun seedDigestForResume(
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

        private suspend fun kotlinx.coroutines.CoroutineScope.streamBodyToTempFile(
            body: ResponseBody,
            digest: MessageDigest,
            channel: FileChannel,
            metaFile: File,
            startingBytes: Long,
            progressTotal: Long,
            progressCallback: FileDownloaderPort.ProgressCallback?,
        ): Long {
            var totalBytesRead = startingBytes
            try {
                DigestInputStream(body.byteStream(), digest).use { inputStream ->
                    totalBytesRead =
                        copyBodyToChannel(
                            inputStream = inputStream,
                            channel = channel,
                            metaFile = metaFile,
                            startingBytes = startingBytes,
                            progressTotal = progressTotal,
                            progressCallback = progressCallback,
                        )
                }

                // Final sync before hash verification to ensure data is durable
                channel.force(true)
                DownloadMetaFile.updateCommittedOffset(metaFile, totalBytesRead)
            } finally {
                channel.close()
            }
            return totalBytesRead
        }

        private fun kotlinx.coroutines.CoroutineScope.copyBodyToChannel(
            inputStream: InputStream,
            channel: FileChannel,
            metaFile: File,
            startingBytes: Long,
            progressTotal: Long,
            progressCallback: FileDownloaderPort.ProgressCallback?,
        ): Long {
            var totalBytesRead = startingBytes
            val buffer = ByteArray(8192)
            var bytesRead = 0
            var bytesSinceLastSync = 0L

            while (isActive && inputStream.read(buffer).also { bytesRead = it } != -1) {
                val byteBuffer = ByteBuffer.wrap(buffer, 0, bytesRead)
                channel.write(byteBuffer)
                totalBytesRead += bytesRead
                bytesSinceLastSync += bytesRead

                // Periodic sync to disk (every 64MB) for durability
                if (bytesSinceLastSync >= SYNC_INTERVAL_BYTES) {
                    channel.force(true)
                    DownloadMetaFile.updateCommittedOffset(metaFile, totalBytesRead)
                    bytesSinceLastSync = 0L
                }

                // Report progress
                progressCallback?.onProgress(totalBytesRead, progressTotal)
            }
            return totalBytesRead
        }

        private fun verifyDownloadedFile(
            digest: MessageDigest,
            config: FileDownloaderPort.FileDownloadConfig,
            tempFile: File,
            metaFile: File,
            totalBytesRead: Long,
            sizeMismatchSubject: String,
        ) {
            // Verify SHA-256 hash after download completes
            val computedHash = digest.digest().toLowercaseHex()
            val expectedHash = config.expectedSha256.lowercase()
            if (computedHash != expectedHash) {
                logger.error(TAG, "SHA-256 mismatch for ${config.filename}. Expected: $expectedHash, Got: $computedHash")
                tempFile.delete()
                metaFile.delete()
                throw FileDownloadException(DownloadHttpErrors.SHA256_MISMATCH_MESSAGE)
            }
            logger.info(TAG, "SHA-256 verified for ${config.filename}")

            if (totalBytesRead != config.expectedSizeBytes) {
                logger.error(TAG, "[MISMATCHED FILE SIZE] $sizeMismatchSubject for ${config.filename}")
                logger.error(TAG, "[MISMATCHED FILE SIZE] Config Size: ${config.expectedSizeBytes}")
                logger.error(TAG, "[MISMATCHED FILE SIZE] Downloaded Size: $totalBytesRead")
                throw FileDownloadException(DownloadHttpErrors.INCOMPLETE_DOWNLOAD_MESSAGE)
            } else {
                logger.info(TAG, "[COMPLETED DOWNLOAD] ${config.filename}. Size: $totalBytesRead")
            }
        }

        private fun renameTempToTarget(
            tempFile: File,
            targetFile: File,
            metaFile: File,
            configFileName: String,
        ) {
            // Rename temp file to target file
            if (targetFile.exists()) {
                targetFile.delete()
            }
            val renameSucceeded = tempFile.renameTo(targetFile)
            if (!renameSucceeded) {
                logger.error(TAG, "Failed to rename temp file to target for $configFileName")
                // If rename fails, throw exception since we can't return a valid file
                if (tempFile.exists()) {
                    throw Exception("Failed to rename downloaded file to target location")
                }
            } else {
                metaFile.delete()
            }
        }

        private data class ContentRange(
            val start: Long,
            val end: Long,
            val total: Long?,
        )

        private fun parseContentRange(header: String?): ContentRange? {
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

        private fun isValidResumeContentRange(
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

        private suspend fun restartFromScratch(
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

        private fun openWriteChannel(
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

        override fun isDownloadCompleteOnDisk(
            targetDirPath: String,
            filename: String,
            expectedSizeBytes: Long,
        ): Boolean {
            val targetFile = DownloadSecurity.resolveDownloadPaths(java.io.File(targetDirPath), filename).targetFile
            return targetFile.exists() && targetFile.length() == expectedSizeBytes
        }

        override fun downloadedFileExists(
            targetDirPath: String,
            filename: String,
        ): Boolean = DownloadSecurity.resolveDownloadPaths(java.io.File(targetDirPath), filename).targetFile.isFile

        override fun prepareResumeOffset(
            targetDirPath: String,
            filename: String,
        ): Long {
            val paths = DownloadSecurity.resolveDownloadPaths(java.io.File(targetDirPath), filename)
            val tempLength = if (paths.tempFile.exists()) paths.tempFile.length() else 0L
            val committedOffset = DownloadMetaFile.safeResumeOffset(paths.metaFile, tempLength)
            DownloadMetaFile.truncateTempToCommittedOffset(paths.tempFile, committedOffset)
            return if (paths.tempFile.exists()) committedOffset else 0L
        }

        override suspend fun getServerFileSize(url: String): Long? =
            withContext(Dispatchers.IO) {
                try {
                    val requestUrl = DownloadSecurity.requireTrustedDownloadUrl(url)
                    val request =
                        Request
                            .Builder()
                            .url(requestUrl)
                            .head()
                            .build()

                    executeWithTrustedRedirects(request).use { response ->
                        if (response.isSuccessful) {
                            response.header("Content-Length")?.toLongOrNull()
                        } else {
                            null
                        }
                    }
                } catch (_: Exception) {
                    null
                }
            }
    }
