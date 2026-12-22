package com.browntowndev.enclave.core.infrastructure.data.download.remote

import com.browntowndev.enclave.application.port.download.FileDownloaderPort
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadMetaFile
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import com.browntowndev.enclave.domain.model.download.ModelFileName
import com.browntowndev.enclave.domain.model.error.FileDownloadException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject

class HttpFileDownloader
    @Inject
    constructor(
        private val okHttpClient: OkHttpClient,
        private val logger: LoggingPort,
    ) : FileDownloaderPort {
        private val requestDelegate = HttpFileDownloaderRequestDelegate(okHttpClient = okHttpClient)
        private val resumeDelegate =
            HttpFileDownloaderResumeDelegate(
                logger = logger,
                downloadWithRetry = { request, config, targetDir, progressCallback ->
                    downloadWithRetry(request, config, targetDir, progressCallback)
                },
            )
        private val streamDelegate = HttpFileDownloaderStreamDelegate(logger = logger)
        private val delegate =
            HttpFileDownloaderDelegate(
                logger = logger,
                requestDelegate = requestDelegate,
                resumeDelegate = resumeDelegate,
                streamDelegate = streamDelegate,
            )

        override suspend fun downloadFile(
            config: FileDownloaderPort.FileDownloadConfig,
            downloadUrl: String,
            targetDir: ModelDownloadDir,
            existingBytes: Long,
            progressCallback: FileDownloaderPort.ProgressCallback?,
        ): FileDownloaderPort.DownloadResult =
            try {
                delegate.downloadFileInternal(config, downloadUrl, targetDir, existingBytes, progressCallback)
            } catch (e: FileDownloadException) {
                throw e
            } catch (e: IOException) {
                throw FileDownloadException(e.message, e)
            }

        private suspend fun downloadWithRetry(
            request: Request,
            config: FileDownloaderPort.FileDownloadConfig,
            targetDir: File,
            progressCallback: FileDownloaderPort.ProgressCallback?,
        ): FileDownloaderPort.DownloadResult =
            withContext(Dispatchers.IO) {
                val filename = DownloadSecurity.requireSafeFileName(config.filename.raw)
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

                requestDelegate.executeWithTrustedRedirects(request).use { response ->
                    resumeDelegate.requireSuccessfulResponse(response, filename, "Download retry failed")

                    val body =
                        response.body ?: run {
                            logger.error(TAG, "Download retry failed for $filename: Empty response body")
                            throw FileDownloadException("Empty response body")
                        }

                    val actualTotalSize = resumeDelegate.resolveActualTotalSize(response, config)
                    logger.info(TAG, "[SIZE] Non-resume path - Using: $actualTotalSize")

                    val digest = MessageDigest.getInstance("SHA-256")

                    val channel = resumeDelegate.openWriteChannel(tempFile, isResuming = false)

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

                    streamDelegate.verifyDownloadedFile(
                        digest = digest,
                        config = config,
                        paths = downloadPaths,
                        totalBytesRead = totalBytesRead,
                        sizeMismatchSubject = "Download retry failed",
                    )
                    streamDelegate.renameTempToTarget(
                        tempFile = tempFile,
                        targetFile = targetFile,
                        metaFile = metaFile,
                        configFileName = config.filename.raw,
                    )

                    FileDownloaderPort.DownloadResult(
                        filePath = DownloadedModelPath(targetFile.absolutePath),
                        bytesDownloaded = totalBytesRead,
                        totalBytes = actualTotalSize.coerceAtLeast(config.expectedSizeBytes),
                        isResumed = false,
                    )
                }
            }

        override fun isDownloadCompleteOnDisk(
            targetDir: ModelDownloadDir,
            filename: ModelFileName,
            expectedSizeBytes: Long,
        ): Boolean {
            val targetFile = DownloadSecurity.resolveDownloadPaths(File(targetDir.raw), filename.raw).targetFile
            return targetFile.exists() && targetFile.length() == expectedSizeBytes
        }

        override fun downloadedFileExists(
            targetDir: ModelDownloadDir,
            filename: ModelFileName,
        ): Boolean = DownloadSecurity.resolveDownloadPaths(File(targetDir.raw), filename.raw).targetFile.isFile

        override fun prepareResumeOffset(
            targetDir: ModelDownloadDir,
            filename: ModelFileName,
        ): Long {
            val paths = DownloadSecurity.resolveDownloadPaths(File(targetDir.raw), filename.raw)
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

                    requestDelegate.executeWithTrustedRedirects(request).use { response ->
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

internal class PreparedDownload(
    val earlyResult: FileDownloaderPort.DownloadResult?,
    val response: Response?,
    val request: Request,
    val downloadPaths: DownloadSecurity.DownloadPaths,
    val filename: String,
)

/** Byte outcome threaded into finalization (ENC-936 grouping). */
internal class DownloadOutcome(
    val totalBytesRead: Long,
    val actualTotalSize: Long,
    val isResuming: Boolean,
)

internal fun finalizeDownloadedFile(
    digest: MessageDigest,
    config: FileDownloaderPort.FileDownloadConfig,
    paths: DownloadSecurity.DownloadPaths,
    outcome: DownloadOutcome,
    operations: DownloadIoOperations,
): FileDownloaderPort.DownloadResult {
    operations.verify(digest, config, paths, outcome.totalBytesRead, "Download failed")
    operations.rename(paths.tempFile, paths.targetFile, paths.metaFile, config.filename.raw)

    return FileDownloaderPort.DownloadResult(
        filePath = DownloadedModelPath(paths.targetFile.absolutePath),
        bytesDownloaded = outcome.totalBytesRead,
        totalBytes = outcome.actualTotalSize.coerceAtLeast(config.expectedSizeBytes),
        isResumed = outcome.isResuming,
    )
}

internal fun resolveDownloadBodyAndSize(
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
