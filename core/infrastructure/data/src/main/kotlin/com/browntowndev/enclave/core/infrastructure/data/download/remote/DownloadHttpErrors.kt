package com.browntowndev.enclave.core.infrastructure.data.download.remote

import com.browntowndev.enclave.application.usecase.download.DownloadModelFilesUseCase
import com.browntowndev.enclave.application.usecase.download.FinalizeDownloadUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.causeChain
import com.browntowndev.enclave.core.infrastructure.data.telemetry.genericOperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

/**
 * Classifies HTTP download failures that should not be retried by WorkManager.
 * Client errors such as 404 indicate a bad catalog URL, not a transient network issue.
 * Integrity failures (SHA-256 or size verification against the catalog) are also
 * non-retryable: the same bytes reproduce the same verdict, so retrying only
 * burns bandwidth (ENC-837).
 *
 * Also owns the download-specific [OperationErrorType] mapping (ENC-834):
 * HTTP-status and integrity classification from the downloader adapter, plus
 * matching the use-case collapse markers defined by the producing use cases
 * ([DownloadModelFilesUseCase.TIMED_OUT_MESSAGE_PREFIX] and friends — the
 * single source for those strings, so producer and consumer cannot drift).
 * The generic typed throwable mapping (socket/timeout/IO) lives in the
 * telemetry package; this classifier delegates to it and then applies the
 * download message mapping across the whole cause chain.
 */
object DownloadHttpErrors {
    const val SHA256_MISMATCH_MESSAGE = "SHA-256 hash mismatch after download"
    const val INCOMPLETE_DOWNLOAD_MESSAGE = "Incomplete download"

    // Markers produced by the download use cases when they collapse typed
    // failures to text; owned by the producing layer, referenced here.
    private const val TIMED_OUT_MESSAGE_MARKER = DownloadModelFilesUseCase.TIMED_OUT_MESSAGE_PREFIX
    private const val CONNECTION_RESET_MESSAGE_MARKER = DownloadModelFilesUseCase.CONNECTION_RESET_MESSAGE_PREFIX
    private const val NO_SPACE_MESSAGE_MARKER = "No space left"
    private const val MISSING_INPUT_MESSAGE_MARKER = FinalizeDownloadUseCase.MISSING_REQUIRED_INPUT_MESSAGE_MARKER
    private const val ASSET_NOT_FOUND_MESSAGE_MARKER = FinalizeDownloadUseCase.ASSET_NOT_FOUND_MESSAGE_MARKER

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
     * timeout/reset markers come from the use-case text collapse;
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
     * Maps a throwable to the bounded telemetry error type: typed
     * network/storage signals anywhere in the cause chain win first
     * (via the generic telemetry mapper), then the download message
     * mapping is applied to each cause-chain message in order, so a
     * wrapper with a null or generic message is classified by a signal
     * carried only by its cause. [com.browntowndev.enclave.domain.model.error.FileDownloadException]
     * wrappers are classified by their preserved cause or embedded message.
     */
    fun operationErrorType(throwable: Throwable?): OperationErrorType {
        val typed = throwable.genericOperationErrorType()
        if (typed != OperationErrorType.UNKNOWN) return typed
        for (current in throwable.causeChain()) {
            val byMessage = operationErrorType(current.message)
            if (byMessage != OperationErrorType.UNKNOWN) return byMessage
        }
        return OperationErrorType.UNKNOWN
    }

    /**
     * [operationErrorType] for [message], or [fallback] when the message
     * classifies as [OperationErrorType.UNKNOWN] (ENC-1187): callers that
     * must emit a concrete type pass their site-specific fallback instead
     * of repeating the UNKNOWN check inline.
     */
    fun operationErrorTypeOrFallback(
        message: String?,
        fallback: OperationErrorType,
    ): OperationErrorType =
        operationErrorType(message).takeIf { it != OperationErrorType.UNKNOWN } ?: fallback

    /**
     * [operationErrorType] for [throwable], or [fallback] when the
     * throwable classifies as [OperationErrorType.UNKNOWN] (ENC-1187).
     */
    fun operationErrorTypeOrFallback(
        throwable: Throwable?,
        fallback: OperationErrorType,
    ): OperationErrorType =
        operationErrorType(throwable).takeIf { it != OperationErrorType.UNKNOWN } ?: fallback

    private val RETRYABLE_CLIENT_ERROR_CODES = setOf(HTTP_REQUEST_TIMEOUT, HTTP_TOO_MANY_REQUESTS)
}
