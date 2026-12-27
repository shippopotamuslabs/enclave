package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.model.error.HttpStatusCodes

/**
 * Shared transport-failure heuristics for model API streaming and retry classification.
 *
 * Retry policy: transient by default. Only explicitly permanent HTTP statuses, messages,
 * or client-error bands are blacklisted from model-API retry.
 */
object ModelApiTransportHeuristics {
    const val HTTP_STATUS_MIN = 100
    const val HTTP_STATUS_MAX = 599
    const val HTTP_BAD_REQUEST = HttpStatusCodes.BAD_REQUEST
    const val HTTP_UNAUTHORIZED = HttpStatusCodes.UNAUTHORIZED
    const val HTTP_FORBIDDEN = HttpStatusCodes.FORBIDDEN
    const val HTTP_NOT_FOUND = HttpStatusCodes.NOT_FOUND
    const val HTTP_REQUEST_TIMEOUT = HttpStatusCodes.REQUEST_TIMEOUT
    const val HTTP_TOO_MANY_REQUESTS = HttpStatusCodes.TOO_MANY_REQUESTS
    const val HTTP_BAD_GATEWAY = HttpStatusCodes.BAD_GATEWAY
    const val HTTP_SERVICE_UNAVAILABLE = HttpStatusCodes.SERVICE_UNAVAILABLE
    const val HTTP_GATEWAY_TIMEOUT = HttpStatusCodes.GATEWAY_TIMEOUT
    private const val HTTP_CLIENT_ERROR_MIN = HttpStatusCodes.CLIENT_ERROR_MIN
    private const val HTTP_CLIENT_ERROR_MAX = HttpStatusCodes.CLIENT_ERROR_MAX

    /** Shared `HTTP 429`-style status pattern (ENC-791). */
    val HTTP_STATUS_WORD_REGEX: Regex = Regex("""(?i)\bHTTP\s+(\d{3})\b""")

    /** Shared bare `429: `-prefix status pattern (ENC-791). */
    val BARE_STATUS_PREFIX_REGEX: Regex = Regex("""\b(\d{3}):\s""")

    /** Substrings marking a transport failure as transient (matched against lowercase messages). */
    private val TRANSIENT_TRANSPORT_MARKERS =
        listOf(
            "idle timeout",
            "upstream idle timeout",
            "provider_unavailable",
            "rate limit",
            "too many requests",
            "timeout",
            "timed out",
            "connection reset",
            "connection refused",
            "temporarily unavailable",
            "service unavailable",
            "bad gateway",
            "gateway timeout",
            "stream ended unexpectedly",
            "internal stream ended unexpectedly",
            "stream failed",
            "eof",
            "socket",
        )

    /**
     * First HTTP status captured by [patterns], in the caller's order, that
     * falls in [HTTP_STATUS_MIN]..[HTTP_STATUS_MAX]; null when no pattern
     * captures an in-range code (ENC-791). The pattern list stays with each
     * caller: the chat classifier and the model-turn classifier order their
     * patterns differently and do not accept the same forms (the chat
     * classifier also accepts `status=`, and its `code[=:]` pattern carries a
     * word boundary the model-turn one lacks).
     */
    fun extractHttpStatus(
        message: String,
        patterns: List<Regex>,
    ): Int? =
        patterns.firstNotNullOfOrNull { pattern ->
            pattern
                .find(message)
                ?.groupValues
                ?.getOrNull(1)
                ?.toIntOrNull()
                ?.takeIf { it in HTTP_STATUS_MIN..HTTP_STATUS_MAX }
        }

    fun isRecoverableStreamTermination(message: String?): Boolean {
        val normalized = message?.lowercase() ?: return false
        return isTransientTransportMessage(normalized)
    }

    fun isTransientHttpStatus(httpStatus: Int?): Boolean =
        when (httpStatus) {
            HTTP_REQUEST_TIMEOUT,
            HTTP_TOO_MANY_REQUESTS,
            HTTP_BAD_GATEWAY,
            HTTP_SERVICE_UNAVAILABLE,
            HTTP_GATEWAY_TIMEOUT,
            -> true
            else -> false
        }

    fun isPermanentHttpStatus(httpStatus: Int?): Boolean =
        when (httpStatus) {
            HTTP_UNAUTHORIZED,
            HTTP_FORBIDDEN,
            HTTP_NOT_FOUND,
            -> true
            else -> false
        }

    fun isTransientTransportMessage(normalizedMessage: String): Boolean =
        TRANSIENT_TRANSPORT_MARKERS.any { marker -> normalizedMessage.contains(marker) }

    fun isTransientTransportErrorType(error: Throwable): Boolean {
        val name = error::class.simpleName?.lowercase().orEmpty()
        return name.contains("timeout") ||
            name.contains("socket") ||
            name.contains("connect") ||
            name.contains("sse") ||
            name.contains("interruptedio")
    }

    fun shouldRetryModelApiFailure(
        error: Throwable,
        normalizedMessage: String,
        httpStatus: Int?,
    ): Boolean =
        when {
            isTransientHttpStatus(httpStatus) -> true
            isPermanentHttpStatus(httpStatus) -> false
            isTransientTransportMessage(normalizedMessage) ||
                isTransientTransportErrorType(error) -> true
            isPermanentTransportMessage(normalizedMessage) -> false
            httpStatus != null && httpStatus in HTTP_CLIENT_ERROR_MIN..HTTP_CLIENT_ERROR_MAX -> false
            else -> true
        }

    fun isPermanentTransportMessage(normalizedMessage: String): Boolean =
        normalizedMessage.contains("invalid api key") ||
            normalizedMessage.contains("incorrect api key") ||
            normalizedMessage.contains("authentication") ||
            normalizedMessage.contains("unauthorized") ||
            normalizedMessage.contains("permission denied") ||
            normalizedMessage.contains("model not found") ||
            normalizedMessage.contains("unsupported model")
}
