package com.browntowndev.enclave.core.infrastructure.data.download.remote
import com.browntowndev.enclave.application.port.download.FileDownloaderPort
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadMetaFile
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.error.FileDownloadException
import com.browntowndev.enclave.domain.util.toLowercaseHex
import kotlinx.coroutines.isActive
import okhttp3.ResponseBody
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.DigestInputStream
import java.security.MessageDigest

internal class HttpFileDownloaderStreamDelegate(
    private val logger: LoggingPort,
) {
    fun verifyDownloadedFile(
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
            logger.error(TAG, "SHA-256 mismatch for ${config.filename.raw}. Expected: $expectedHash, Got: $computedHash")
            paths.tempFile.delete()
            paths.metaFile.delete()
            throw FileDownloadException(DownloadHttpErrors.SHA256_MISMATCH_MESSAGE)
        }
        logger.info(TAG, "SHA-256 verified for ${config.filename.raw}")

        if (totalBytesRead != config.expectedSizeBytes) {
            logger.error(TAG, "[MISMATCHED FILE SIZE] $sizeMismatchSubject for ${config.filename.raw}")
            logger.error(TAG, "[MISMATCHED FILE SIZE] Config Size: ${config.expectedSizeBytes}")
            logger.error(TAG, "[MISMATCHED FILE SIZE] Downloaded Size: $totalBytesRead")
            throw FileDownloadException(DownloadHttpErrors.INCOMPLETE_DOWNLOAD_MESSAGE)
        } else {
            logger.info(TAG, "[COMPLETED DOWNLOAD] ${config.filename.raw}. Size: $totalBytesRead")
        }
    }

    fun renameTempToTarget(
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
}

internal suspend fun kotlinx.coroutines.CoroutineScope.streamBodyToTempFile(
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

internal fun kotlinx.coroutines.CoroutineScope.copyBodyToChannel(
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
