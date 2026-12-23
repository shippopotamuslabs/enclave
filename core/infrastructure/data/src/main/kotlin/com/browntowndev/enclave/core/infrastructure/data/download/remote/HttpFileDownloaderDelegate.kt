package com.browntowndev.enclave.core.infrastructure.data.download.remote
import com.browntowndev.enclave.application.port.download.FileDownloaderPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

internal class HttpFileDownloaderDelegate(
    private val logger: LoggingPort,
    private val requestDelegate: HttpFileDownloaderRequestDelegate,
    private val resumeDelegate: HttpFileDownloaderResumeDelegate,
    private val streamDelegate: HttpFileDownloaderStreamDelegate,
) {
    suspend fun downloadFileInternal(
        config: FileDownloaderPort.FileDownloadConfig,
        downloadUrl: String,
        targetDir: ModelDownloadDir,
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
                            targetDir = targetDir,
                            existingBytes = existingBytes,
                            progressCallback = progressCallback,
                        ),
                    log = DownloadLog(loggingPort = logger, tag = TAG),
                    operations =
                        DownloadRequestOperations(
                            buildRequest = requestDelegate::buildDownloadRequest,
                            executeRequest = requestDelegate::executeWithTrustedRedirects,
                            restartIfInvalid = resumeDelegate::restartResultIfResumeInvalid,
                        ),
                )
            prepared.earlyResult?.let { return@withContext it }
            consumePreparedDownload(prepared, config, existingBytes, progressCallback)
        }

    private suspend fun consumePreparedDownload(
        prepared: PreparedDownload,
        config: FileDownloaderPort.FileDownloadConfig,
        existingBytes: Long,
        progressCallback: FileDownloaderPort.ProgressCallback?,
    ): FileDownloaderPort.DownloadResult =
        coroutineScope {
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
                            requireTrusted = requestDelegate::requireTrustedFinalResponse,
                            requireSuccessful = resumeDelegate::requireSuccessfulResponse,
                            actualExisting = resumeDelegate::actualExistingBytesAfterRangeCheck,
                            seedDigest = resumeDelegate::seedDigestForResume,
                            openChannel = resumeDelegate::openWriteChannel,
                            streamBody = { body, digest, channel, metaFile, progress ->
                                coroutineScope {
                                    streamBodyToTempFile(
                                        body,
                                        digest,
                                        channel,
                                        metaFile,
                                        progress,
                                    )
                                }
                            },
                            parseTotal = { header -> resumeDelegate.parseContentRange(header)?.total },
                            verify = streamDelegate::verifyDownloadedFile,
                            rename = streamDelegate::renameTempToTarget,
                        ),
                )
            }
        }
}
