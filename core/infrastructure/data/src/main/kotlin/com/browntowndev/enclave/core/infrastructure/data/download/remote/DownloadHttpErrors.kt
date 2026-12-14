package com.browntowndev.enclave.core.infrastructure.data.download.remote

import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Classifies HTTP download failures that should not be retried by WorkManager.
 * Client errors such as 404 indicate a bad catalog URL, not a transient network issue.
 * Integrity failures (SHA-256 or size verification against the catalog) are also
 * non-retryable: the same bytes reproduce the same verdict, so retrying only
 * burns bandwidth (ENC-837).
 *
 * Also owns the download [OperationErrorType] mapping (ENC-834): failure
 * signals reach download workers as message strings (the download use cases
 * collapse per-file failures to text), so classification stays in this one
 * classifier instead of per-worker string matching. Typed throwable signals
 * are preferred whenever a real throwable is available.
 */
object DownloadHttpErrors {
    const val SHA256_MISMATCH_MESSAGE = "SHA-256 hash mismatch after download"
    const val INCOMPLETE_DOWNLOAD_MESSAGE = "Incomplete download"

    // Message prefixes/markers produced by DownloadModelFilesUseCase and
    // FinalizeDownloadUseCase when they collapse typed failures to text.
    private const val TIMED_OUT_MESSAGE_MARKER = "Download timed out"
    private const val CONNECTION_RESET_MESSAGE_MARKER = "Connection reset"
    private const val NO_SPACE_MESSAGE_MARKER = "No space left"
    private const val MISSING_INPUT_MESSAGE_MARKER = "Missing required input"
    private const val ASSET_NOT_FOUND_MESSAGE_MARKER = "Asset not found"

    private val INTEGRITY_FAILURE_MARKERS = listOf(SHA256_MISMATCH_MESSAGE, INCOMPLETE_DOWNLOAD_MESSAGE)

    private val HTTP_STATUS_PATTERN = Regex("""HTTP (\d{3})""")
    private const val HTTP_CLIENT_ERROR_MIN = 400
    private const val HTTP_CLIENT_ERROR_MAX = 499
    private const val HTTP_SERVER_ERROR_MIN = 500
    private const val HTTP_SERVER_ERROR_MAX = 599
    private const val HTTP_REQUEST_TIMEOUT = 408
    private const val HTTP_TOO_MANY_REQUESTS = 429

    fun isNonRetryable(message: String?): Boolean {
        if (message != null && INTEGRITY_FAILURE_MARKERS.any { it in message }) {
            return true
        }
        val code = httpStatusCode(message) ?: return false
        return code in HTTP_CLIENT_ERROR_MIN..HTTP_CLIENT_ERROR_MAX && code !in RETRYABLE_CLIENT_ERROR_CODES
    }

    /** The HTTP status code embedded in a download failure message, if any. */
    fun httpStatusCode(message: String?): Int? =
        message
            ?.let {
                HTTP_STATUS_PATTERN
                    .find(it)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.toIntOrNull()
            }

    /**
     * Maps a download failure message to the bounded telemetry error type.
     * Integrity markers and HTTP codes come from the downloader adapter;
     * timeout/reset/storage markers come from the use-case text collapse;
     * finalize validation/not-found markers come from
     * `FinalizeDownloadUseCase` outcome messages, which carry no typed
     * signal. Anything unrecognized is [OperationErrorType.UNKNOWN].
     */
    fun operationErrorType(message: String?): OperationErrorType {
        val text = message ?: return OperationErrorType.UNKNOWN
        val code = httpStatusCode(text)
        return when {
            SHA256_MISMATCH_MESSAGE in text -> OperationErrorType.SHA256_MISMATCH
            code == HTTP_TOO_MANY_REQUESTS -> OperationErrorType.RATE_LIMITED
            code == HTTP_REQUEST_TIMEOUT -> OperationErrorType.NETWORK_TIMEOUT
            code in HTTP_CLIENT_ERROR_MIN..HTTP_CLIENT_ERROR_MAX -> OperationErrorType.HTTP_4XX
            code in HTTP_SERVER_ERROR_MIN..HTTP_SERVER_ERROR_MAX -> OperationErrorType.HTTP_5XX
            TIMED_OUT_MESSAGE_MARKER in text -> OperationErrorType.NETWORK_TIMEOUT
            CONNECTION_RESET_MESSAGE_MARKER in text -> OperationErrorType.NETWORK_OFFLINE
            NO_SPACE_MESSAGE_MARKER in text -> OperationErrorType.INSUFFICIENT_STORAGE
            ASSET_NOT_FOUND_MESSAGE_MARKER in text -> OperationErrorType.RESOURCE_NOT_FOUND
            MISSING_INPUT_MESSAGE_MARKER in text -> OperationErrorType.VALIDATION_FAILED
            else -> OperationErrorType.UNKNOWN
        }
    }

    /**
     * Maps a throwable (walking its cause chain for typed network/storage
     * signals) to the bounded telemetry error type, falling back to the
     * message mapping above. [com.browntowndev.enclave.domain.model.error.FileDownloadException]
     * wrappers are classified by their preserved cause or embedded message.
     */
    fun operationErrorType(throwable: Throwable?): OperationErrorType {
        var current = throwable
        val seen = mutableSetOf<Throwable>()
        var typed: OperationErrorType? = null
        while (current != null && seen.add(current) && typed == null) {
            typed =
                when (current) {
                    is SocketTimeoutException -> OperationErrorType.NETWORK_TIMEOUT
                    is UnknownHostException -> OperationErrorType.NETWORK_OFFLINE
                    is ConnectException -> OperationErrorType.NETWORK_OFFLINE
                    is SocketException -> OperationErrorType.NETWORK_OFFLINE
                    is IOException ->
                        if (NO_SPACE_MESSAGE_MARKER in (current.message ?: "")) {
                            OperationErrorType.INSUFFICIENT_STORAGE
                        } else {
                            null
                        }
                    else -> null
                }
            if (typed == null) {
                current = current.cause
            }
        }
        return typed ?: operationErrorType(throwable?.message)
    }

    private val RETRYABLE_CLIENT_ERROR_CODES = setOf(HTTP_REQUEST_TIMEOUT, HTTP_TOO_MANY_REQUESTS)
}
