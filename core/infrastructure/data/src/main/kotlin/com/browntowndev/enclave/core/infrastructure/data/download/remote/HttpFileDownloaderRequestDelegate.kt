package com.browntowndev.enclave.core.infrastructure.data.download.remote
import com.browntowndev.enclave.application.port.download.FileDownloaderPort
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadMetaFile
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import com.browntowndev.enclave.domain.model.error.FileDownloadException
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.File
import java.nio.channels.FileChannel
import java.security.MessageDigest

internal const val TAG = "HttpFileDownloader"

// Sync to disk every 64MB to balance durability with download performance.
// Per-chunk fsync (every 8KB) caused 20-30x slowdown due to blocking I/O.

internal const val SYNC_INTERVAL_BYTES = 64L * 1024 * 1024

internal const val HTTP_RANGE_NOT_SATISFIABLE = 416

internal const val HTTP_PARTIAL_CONTENT = 206

internal const val MAX_REDIRECTS = 5

internal val CONTENT_RANGE_REGEX =
    Regex("""^bytes\s+(\d+)-(\d+)/(\d+|\*)$""", RegexOption.IGNORE_CASE)

// ENC-943 (LongParameterList, 9 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class DownloadIoOperations(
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
internal class DownloadProgress(
    val startingBytes: Long,
    val progressTotal: Long,
    val progressCallback: FileDownloaderPort.ProgressCallback?,
)

/** Request/paths/filename threaded through the resume-restart path (ENC-936 grouping). */
internal class ResumeRestartTarget(
    val requestUrl: HttpUrl,
    val paths: DownloadSecurity.DownloadPaths,
    val filename: String,
)

/** Logging port + tag pair threaded through download preparation (ENC-936 grouping). */
internal class DownloadLog(
    val loggingPort: LoggingPort,
    val tag: String,
)

/** Download coordinates threaded from downloadFileInternal into preparation (ENC-936 grouping). */
internal class DownloadRequestTarget(
    val downloadUrl: String,
    val targetDir: ModelDownloadDir,
    val existingBytes: Long,
    val progressCallback: FileDownloaderPort.ProgressCallback?,
)

/** Request-building collaborators for download preparation (ENC-936 grouping). */
internal class DownloadRequestOperations(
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
internal class DownloadExchange(
    val request: Request,
    val response: Response,
)

/** Config/paths/filename for the response-consumption stage (ENC-936 grouping). */
internal class DownloadFiles(
    val config: FileDownloaderPort.FileDownloadConfig,
    val paths: DownloadSecurity.DownloadPaths,
    val filename: String,
)

/** Resume state + progress callback for the response-consumption stage (ENC-936 grouping). */
internal class ResumeProgress(
    val existingBytes: Long,
    val isResuming: Boolean,
    val progressCallback: FileDownloaderPort.ProgressCallback?,
)

internal suspend fun prepareDownloadResponse(
    config: FileDownloaderPort.FileDownloadConfig,
    target: DownloadRequestTarget,
    log: DownloadLog,
    operations: DownloadRequestOperations,
): PreparedDownload {
    val targetDir = File(target.targetDir.raw)
    // Log model info for debugging
    log.loggingPort.info(
        log.tag,
        "[DOWNLOAD_START] url=${target.downloadUrl}, sizeBytes=${config.expectedSizeBytes}, " +
            "existingBytes=${target.existingBytes} filename=${config.filename.raw}",
    )

    val requestUrl = DownloadSecurity.requireTrustedDownloadUrl(target.downloadUrl)
    val filename = DownloadSecurity.requireSafeFileName(config.filename.raw)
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

internal suspend fun kotlinx.coroutines.CoroutineScope.consumeDownloadResponse(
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

internal class HttpFileDownloaderRequestDelegate(
    private val okHttpClient: OkHttpClient,
) {
    fun executeWithTrustedRedirects(initialRequest: Request): Response {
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

    fun requireTrustedFinalResponse(
        initialRequest: Request,
        response: Response,
    ) {
        if (response.priorResponse?.isRedirect == true) {
            DownloadSecurity.requireTrustedRedirect(initialRequest.url, response.request.url)
        }
    }

    fun nextRedirectRequest(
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

    fun buildDownloadRequest(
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
}
