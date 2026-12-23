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
                val prepared =
                    prepareDownloadResponse(
                        config = config,
                        target =
                            DownloadRequestTarget(
                                downloadUrl = downloadUrl,
                                targetDirPath = targetDirPath,
                                existingBytes = existingBytes,
                                progressCallback = progressCallback,
                            ),
                        log = DownloadLog(loggingPort = logger, tag = TAG),
                        operations =
                            DownloadRequestOperations(
                                buildRequest = ::buildDownloadRequest,
                                executeRequest = ::executeWithTrustedRedirects,
                                restartIfInvalid = ::restartResultIfResumeInvalid,
                            ),
                    )
                prepared.earlyResult?.let { return@withContext it }

                checkNotNull(prepared.response).use { response ->
                    consumeDownloadResponse(
                        exchange =
                            DownloadExchange(
                                request = prepared.request,
                                response = response,
                            ),
                        files =
                            DownloadFiles(
                                config = config,
                                paths = prepared.downloadPaths,
                                filename = prepared.filename,
                            ),
                        resume =
                            ResumeProgress(
                                existingBytes = existingBytes,
                                isResuming = response.code == HTTP_PARTIAL_CONTENT,
                                progressCallback = progressCallback,
                            ),
                        log = DownloadLog(loggingPort = logger, tag = TAG),
                        operations =
                            DownloadIoOperations(
                                requireTrusted = ::requireTrustedFinalResponse,
                                requireSuccessful = ::requireSuccessfulResponse,
                                actualExisting = ::actualExistingBytesAfterRangeCheck,
                                seedDigest = ::seedDigestForResume,
                                openChannel = ::openWriteChannel,
                                streamBody = { body, digest, channel, metaFile, progress ->
                                    streamBodyToTempFile(
                                        body,
                                        digest,
                                        channel,
                                        metaFile,
                                        progress,
                                    )
                                },
                                parseTotal = { header -> parseContentRange(header)?.total },
                                verify = ::verifyDownloadedFile,
                                rename = ::renameTempToTarget,
                            ),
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
                            progress =
                                DownloadProgress(
                                    startingBytes = 0L,
                                    progressTotal = actualTotalSize,
                                    progressCallback = progressCallback,
                                ),
                        )

                    // Ensure we don't proceed to hash verification or rename if cancelled
                    ensureActive()

                    verifyDownloadedFile(
                        digest = digest,
                        config = config,
                        paths = downloadPaths,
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
                        reason = "HTTP 206 Content-Range mismatch for ${target.filename}: Content-Range='$contentRange', " +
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
            progress: DownloadProgress,
        ): Long {
            var totalBytesRead = progress.startingBytes
            try {
                DigestInputStream(body.byteStream(), digest).use { inputStream ->
                    totalBytesRead =
                        copyBodyToChannel(
                            inputStream = inputStream,
                            channel = channel,
                            metaFile = metaFile,
                            progress = progress,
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
            progress: DownloadProgress,
        ): Long {
            var totalBytesRead = progress.startingBytes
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
                progress.progressCallback?.onProgress(totalBytesRead, progress.progressTotal)
            }
            return totalBytesRead
        }

        private fun verifyDownloadedFile(
            digest: MessageDigest,
            config: FileDownloaderPort.FileDownloadConfig,
            paths: DownloadSecurity.DownloadPaths,
            totalBytesRead: Long,
            sizeMismatchSubject: String,
        ) {
            // Verify SHA-256 hash after download completes
            val computedHash = digest.digest().toLowercaseHex()
            val expectedHash = config.expectedSha256.lowercase()
            if (computedHash != expectedHash) {
                logger.error(TAG, "SHA-256 mismatch for ${config.filename}. Expected: $expectedHash, Got: $computedHash")
                paths.tempFile.delete()
                paths.metaFile.delete()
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

private class PreparedDownload(
    val earlyResult: FileDownloaderPort.DownloadResult?,
    val response: Response?,
    val request: Request,
    val downloadPaths: DownloadSecurity.DownloadPaths,
    val filename: String,
)

private class DownloadIoOperations(
    val requireTrusted: (Request, Response) -> Unit,
    val requireSuccessful: (Response, String, String) -> Unit,
    val actualExisting: (Boolean, Long, File, File, String) -> Long,
    val seedDigest: (File, Boolean, Long, MessageDigest) -> Unit,
    val openChannel: (File, Boolean) -> FileChannel,
    val streamBody: suspend (
        ResponseBody,
        MessageDigest,
        FileChannel,
        File,
        DownloadProgress,
    ) -> Long,
    val parseTotal: (String?) -> Long?,
    val verify: (MessageDigest, FileDownloaderPort.FileDownloadConfig, DownloadSecurity.DownloadPaths, Long, String) -> Unit,
    val rename: (File, File, File, String) -> Unit,
)

/** Streaming progress inputs shared by the body-copy helpers (ENC-936 grouping). */
private class DownloadProgress(
    val startingBytes: Long,
    val progressTotal: Long,
    val progressCallback: FileDownloaderPort.ProgressCallback?,
)

/** Request/paths/filename threaded through the resume-restart path (ENC-936 grouping). */
private class ResumeRestartTarget(
    val requestUrl: HttpUrl,
    val paths: DownloadSecurity.DownloadPaths,
    val filename: String,
)

/** Logging port + tag pair threaded through download preparation (ENC-936 grouping). */
private class DownloadLog(
    val loggingPort: LoggingPort,
    val tag: String,
)

/** Download coordinates threaded from downloadFileInternal into preparation (ENC-936 grouping). */
private class DownloadRequestTarget(
    val downloadUrl: String,
    val targetDirPath: String,
    val existingBytes: Long,
    val progressCallback: FileDownloaderPort.ProgressCallback?,
)

/** Request-building collaborators for download preparation (ENC-936 grouping). */
private class DownloadRequestOperations(
    val buildRequest: (HttpUrl, Long) -> Request,
    val executeRequest: (Request) -> Response,
    val restartIfInvalid: suspend (
        Response,
        Long,
        FileDownloaderPort.FileDownloadConfig,
        ResumeRestartTarget,
        FileDownloaderPort.ProgressCallback?,
    ) -> FileDownloaderPort.DownloadResult?,
)

/** Request/response pair consumed after preparation (ENC-936 grouping). */
private class DownloadExchange(
    val request: Request,
    val response: Response,
)

/** Config/paths/filename for the response-consumption stage (ENC-936 grouping). */
private class DownloadFiles(
    val config: FileDownloaderPort.FileDownloadConfig,
    val paths: DownloadSecurity.DownloadPaths,
    val filename: String,
)

/** Resume state + progress callback for the response-consumption stage (ENC-936 grouping). */
private class ResumeProgress(
    val existingBytes: Long,
    val isResuming: Boolean,
    val progressCallback: FileDownloaderPort.ProgressCallback?,
)

/** Byte outcome threaded into finalization (ENC-936 grouping). */
private class DownloadOutcome(
    val totalBytesRead: Long,
    val actualTotalSize: Long,
    val isResuming: Boolean,
)

private suspend fun prepareDownloadResponse(
    config: FileDownloaderPort.FileDownloadConfig,
    target: DownloadRequestTarget,
    log: DownloadLog,
    operations: DownloadRequestOperations,
): PreparedDownload {
    val targetDir = File(target.targetDirPath)
    // Log model info for debugging
    log.loggingPort.info(
        log.tag,
        "[DOWNLOAD_START] url=${target.downloadUrl}, sizeBytes=${config.expectedSizeBytes}, " +
            "existingBytes=${target.existingBytes} filename=${config.filename}",
    )

    val requestUrl = DownloadSecurity.requireTrustedDownloadUrl(target.downloadUrl)
    val filename = DownloadSecurity.requireSafeFileName(config.filename)
    val downloadPaths = DownloadSecurity.resolveDownloadPaths(targetDir, filename)
    val metaFile = downloadPaths.metaFile

    DownloadMetaFile.write(
        metaFile = metaFile,
        expectedSizeBytes = config.expectedSizeBytes,
        expectedSha256 = config.expectedSha256,
        committedOffset = target.existingBytes,
    )

    val request = operations.buildRequest(requestUrl, target.existingBytes)

    val initialResponse = operations.executeRequest(request)
    val earlyResult =
        operations.restartIfInvalid(
            initialResponse,
            target.existingBytes,
            config,
            ResumeRestartTarget(requestUrl = requestUrl, paths = downloadPaths, filename = filename),
            target.progressCallback,
        )
    return PreparedDownload(
        earlyResult = earlyResult,
        response = if (earlyResult == null) initialResponse else null,
        request = request,
        downloadPaths = downloadPaths,
        filename = filename,
    )
}

private suspend fun kotlinx.coroutines.CoroutineScope.consumeDownloadResponse(
    exchange: DownloadExchange,
    files: DownloadFiles,
    resume: ResumeProgress,
    log: DownloadLog,
    operations: DownloadIoOperations,
): FileDownloaderPort.DownloadResult {
    val tempFile = files.paths.tempFile
    val metaFile = files.paths.metaFile

    operations.requireTrusted(exchange.request, exchange.response)
    operations.requireSuccessful(exchange.response, files.filename, "Download failed")

    val actualExistingBytes =
        operations.actualExisting(resume.isResuming, resume.existingBytes, tempFile, metaFile, files.filename)

    val (body, actualTotalSize) =
        resolveDownloadBodyAndSize(
            response = exchange.response,
            filename = files.filename,
            config = files.config,
            log = log,
            parseTotal = operations.parseTotal,
        )

    var totalBytesRead = actualExistingBytes

    val digest = MessageDigest.getInstance("SHA-256")

    // If resuming, seed the digest with existing bytes from the temp file
    operations.seedDigest(tempFile, resume.isResuming, actualExistingBytes, digest)

    val channel = operations.openChannel(tempFile, resume.isResuming)

    totalBytesRead =
        operations.streamBody(
            body,
            digest,
            channel,
            metaFile,
            DownloadProgress(
                startingBytes = actualExistingBytes,
                progressTotal = actualTotalSize.coerceAtLeast(files.config.expectedSizeBytes),
                progressCallback = resume.progressCallback,
            ),
        )

    // Ensure we don't proceed to hash verification or rename if cancelled
    ensureActive()

    return finalizeDownloadedFile(
        digest = digest,
        config = files.config,
        paths = files.paths,
        outcome =
            DownloadOutcome(
                totalBytesRead = totalBytesRead,
                actualTotalSize = actualTotalSize,
                isResuming = resume.isResuming,
            ),
        operations = operations,
    )
}

private fun finalizeDownloadedFile(
    digest: MessageDigest,
    config: FileDownloaderPort.FileDownloadConfig,
    paths: DownloadSecurity.DownloadPaths,
    outcome: DownloadOutcome,
    operations: DownloadIoOperations,
): FileDownloaderPort.DownloadResult {
    operations.verify(digest, config, paths, outcome.totalBytesRead, "Download failed")
    operations.rename(paths.tempFile, paths.targetFile, paths.metaFile, config.filename)

    return FileDownloaderPort.DownloadResult(
        filePath = paths.targetFile.absolutePath,
        bytesDownloaded = outcome.totalBytesRead,
        totalBytes = outcome.actualTotalSize.coerceAtLeast(config.expectedSizeBytes),
        isResumed = outcome.isResuming,
    )
}

private fun resolveDownloadBodyAndSize(
    response: Response,
    filename: String,
    config: FileDownloaderPort.FileDownloadConfig,
    log: DownloadLog,
    parseTotal: (String?) -> Long?,
): Pair<ResponseBody, Long> {
    val body =
        response.body ?: run {
            log.loggingPort.error(log.tag, "Download failed for $filename: Empty response body")
            throw FileDownloadException("Empty response body")
        }

    // Use Content-Length when no resume (existingBytes == 0)
    // Use Content-Range total when resuming (existingBytes > 0)
    val serverContentLength = response.header("Content-Length")?.toLongOrNull()
    val contentRangeTotal = parseTotal(response.header("Content-Range"))

    val actualTotalSize = contentRangeTotal ?: serverContentLength ?: config.expectedSizeBytes
    log.loggingPort.info(log.tag, "[SIZE] Server Content-Length: $serverContentLength bytes")
    log.loggingPort.info(log.tag, "[SIZE] Using $actualTotalSize bytes for progress")
    return body to actualTotalSize
}
