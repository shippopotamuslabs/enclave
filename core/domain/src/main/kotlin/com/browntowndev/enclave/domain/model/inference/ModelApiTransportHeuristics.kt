package com.browntowndev.enclave.domain.model.inference

/**
 * Shared transport-failure heuristics for model API streaming and retry classification.
 *
 * Retry policy: transient by default. Only explicitly permanent HTTP statuses, messages,
 * or client-error bands are blacklisted from model-API retry.
 */
object ModelApiTransportHeuristics {
    const val HTTP_STATUS_MIN = 100
    const val HTTP_STATUS_MAX = 599
    const val HTTP_BAD_REQUEST = 400
    const val HTTP_UNAUTHORIZED = 401
    const val HTTP_FORBIDDEN = 403
    const val HTTP_NOT_FOUND = 404
    const val HTTP_REQUEST_TIMEOUT = 408
    const val HTTP_TOO_MANY_REQUESTS = 429
    const val HTTP_BAD_GATEWAY = 502
    const val HTTP_SERVICE_UNAVAILABLE = 503
    const val HTTP_GATEWAY_TIMEOUT = 504
    private const val HTTP_CLIENT_ERROR_MIN = HTTP_BAD_REQUEST
    private const val HTTP_CLIENT_ERROR_MAX = 499

    /** Shared `HTTP 429`-style status pattern (ENC-791). */
    val HTTP_STATUS_WORD_REGEX: Regex = Regex("""(?i)\bHTTP\s+(\d{3})\b""")

    /** Shared bare `429: `-prefix status pattern (ENC-791). */
    val BARE_STATUS_PREFIX_REGEX: Regex = Regex("""\b(\d{3}):\s""")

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
        normalizedMessage.contains("idle timeout") ||
            normalizedMessage.contains("upstream idle timeout") ||
            normalizedMessage.contains("provider_unavailable") ||
            normalizedMessage.contains("rate limit") ||
            normalizedMessage.contains("too many requests") ||
            normalizedMessage.contains("timeout") ||
            normalizedMessage.contains("timed out") ||
            normalizedMessage.contains("connection reset") ||
            normalizedMessage.contains("connection refused") ||
            normalizedMessage.contains("temporarily unavailable") ||
            normalizedMessage.contains("service unavailable") ||
            normalizedMessage.contains("bad gateway") ||
            normalizedMessage.contains("gateway timeout") ||
            normalizedMessage.contains("stream ended unexpectedly") ||
            normalizedMessage.contains("internal stream ended unexpectedly") ||
            normalizedMessage.contains("stream failed") ||
            normalizedMessage.contains("eof") ||
            normalizedMessage.contains("socket")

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
