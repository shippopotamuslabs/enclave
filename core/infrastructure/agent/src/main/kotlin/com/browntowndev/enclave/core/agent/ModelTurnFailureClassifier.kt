package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.error.HttpStatusCodes
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ModelApiTransportHeuristics

/**
 * Maps host model-transport failures into Rust [`submit_model_turn_failure`] reports.
 *
 * Typed [ProvidedInferenceException] failures carry their server code, HTTP
 * status, and `Retry-After` delay as structured fields (ENC-1191): those
 * fields win over message text, so a server `rate_limited` can never be
 * re-derived into another failure's name. Untyped failures keep the
 * message-text extraction below.
 */
internal object ModelTurnFailureClassifier {
    /**
     * Delay applied before retrying an HTTP 429 when the server sent no
     * `Retry-After` (ENC-1191). Without a floor the Rust exponential base
     * (1s, 2s, 4s) retries a rate limit in a burst.
     */
    private const val RATE_LIMIT_BACKOFF_FLOOR_MS = 5_000uL

    fun classify(
        error: Throwable,
        partialOutputChars: Int,
    ): FfiModelTurnFailureReport {
        val typed = TypedProvidedFailure.find(error)
        val message = buildMessage(error)
        val httpStatus = typed?.httpStatus?.toUShort() ?: extractHttpStatus(message)
        val providerCode =
            typed?.let { TypedProvidedFailure.providerCode(it) } ?: extractProviderCode(message)
        val errorClass =
            when (typed) {
                null ->
                    if (hasIllegalStateCause(error) || isPermanent(error, message, httpStatus)) {
                        FfiModelApiErrorClass.PERMANENT
                    } else {
                        FfiModelApiErrorClass.TRANSIENT
                    }
                else -> TypedProvidedFailure.errorClass(typed, httpStatus?.toInt())
            }
        val serverRetryAfterMs = serverRetryAfterMsOf(typed, message)
        val floorApplied =
            errorClass == FfiModelApiErrorClass.TRANSIENT &&
                serverRetryAfterMs == null &&
                httpStatus?.toInt() == HttpStatusCodes.TOO_MANY_REQUESTS
        val retryAfterMs = serverRetryAfterMs ?: if (floorApplied) RATE_LIMIT_BACKOFF_FLOOR_MS else null
        val honest = honestMessage(message, providerCode, httpStatus, floorApplied)
        return FfiModelTurnFailureReport(
            errorClass = errorClass,
            httpStatus = httpStatus,
            providerCode = providerCode,
            message = honest,
            hadPartialOutput = partialOutputChars > 0,
            partialOutputChars = partialOutputChars.coerceAtLeast(0).toUInt(),
            retryAfterMs = retryAfterMs,
        )
    }

    private fun serverRetryAfterMsOf(
        typed: ProvidedInferenceException?,
        message: String,
    ): ULong? =
        // Typed failures win outright (ENC-1191 chomp): an explicit value
        // (including 0) is used as-is, and an absent typed value must not
        // fall back to a retry_after= token in message text.
        if (typed != null) {
            TypedProvidedFailure.retryAfterMs(typed)
        } else {
            extractRetryAfterMs(message)?.takeIf { it > 0uL }
        }

    /**
     * Appends the structured server code/status tokens the typed fields
     * carry, so the terminal detail and diagnostics name the failure that
     * actually occurred even when they only keep this message text.
     */
    private fun honestMessage(
        base: String,
        providerCode: String?,
        httpStatus: UShort?,
        floorApplied: Boolean,
    ): String {
        val suffix = buildString {
            if (!providerCode.isNullOrBlank() && !base.contains(providerCode)) {
                append(" provider_code=").append(providerCode)
            }
            if (httpStatus != null && !base.contains("HTTP $httpStatus") && !base.contains("status=$httpStatus")) {
                append(" HTTP ").append(httpStatus)
            }
            if (floorApplied) {
                append(" (no server Retry-After; ${RATE_LIMIT_BACKOFF_FLOOR_MS}ms backoff floor)")
            }
        }
        return (base + suffix).trim()
    }

    private fun buildMessage(error: Throwable): String {
        val root = generateSequence(error) { it.cause }.last()
        return buildString {
            append(root::class.simpleName ?: "Error")
            root.message?.let { append(": ").append(it) }
            if (error !== root) {
                error.message?.let { append(" [").append(it).append(']') }
            }
        }
    }

    // Pattern order is this classifier's own (ENC-791): code[=:] first (no
    // word boundary, unlike the chat classifier), then the shared HTTP and
    // bare-prefix patterns. There is no status= form here.
    private val HTTP_STATUS_PATTERNS =
        listOf(
            Regex("""code[=:]\s*(\d{3})""", RegexOption.IGNORE_CASE),
            ModelApiTransportHeuristics.HTTP_STATUS_WORD_REGEX,
            ModelApiTransportHeuristics.BARE_STATUS_PREFIX_REGEX,
        )

    private fun extractHttpStatus(message: String): UShort? =
        ModelApiTransportHeuristics.extractHttpStatus(message, HTTP_STATUS_PATTERNS)?.toUShort()

    private fun extractProviderCode(message: String): String? {
        val match =
            Regex("""provider_code[=:]\s*"?([^",}\s]+)"?""", RegexOption.IGNORE_CASE)
                .find(message)
        return match?.groupValues?.getOrNull(1)
    }

    private fun extractRetryAfterMs(message: String): ULong? {
        val match =
            Regex("""retry[-_ ]after[=:]\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(message)
        return match?.groupValues?.getOrNull(1)?.toULongOrNull()
    }

    private fun hasIllegalStateCause(error: Throwable): Boolean =
        generateSequence(error) { it.cause }.any { it is IllegalStateException }

    private fun isPermanent(
        error: Throwable,
        message: String,
        httpStatus: UShort?,
    ): Boolean =
        !ModelApiTransportHeuristics.shouldRetryModelApiFailure(
            error = error,
            normalizedMessage = message.lowercase(),
            httpStatus = httpStatus?.toInt(),
        )
}
