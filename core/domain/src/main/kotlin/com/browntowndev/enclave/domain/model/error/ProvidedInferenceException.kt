package com.browntowndev.enclave.domain.model.error

/**
 * Typed failures of the Provided (inference-proxy) path (ENC-1148), mapped
 * from the proxy's frozen `{error:{code,message}}` vocabulary. Distinct
 * subtypes so callers can react (re-auth, entitlement, allowance, retry)
 * instead of parsing strings. The four shared billing/session subtypes
 * are reused by the speech-relay mapping (ENC-1167); relay-only failures
 * live in [SpeechRelayException]. Messages never carry tokens or secrets.
 */
sealed class ProvidedInferenceException(
    message: String,
    cause: Throwable? = null,
    /**
     * HTTP status behind this subtype, for
     * [com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.fromHttpStatus].
     * Null when the failure carries no HTTP response.
     */
    val httpStatus: Int?,
    /**
     * Server `Retry-After` delay in milliseconds (ENC-1191), parsed from the
     * response header at the HTTP edge. Null when the server sent none.
     */
    val retryAfterMs: Long? = null,
) : InferenceException(message, cause) {
    /** 401 `unauthenticated`: missing, bad, or revoked Firebase ID token. */
    class Unauthenticated(cause: Throwable? = null) :
        ProvidedInferenceException("Provided inference requires a valid signed-in session.", cause, HttpStatusCodes.UNAUTHORIZED)

    /** 403 `entitlement_required`. */
    class EntitlementRequired(val code: String) :
        ProvidedInferenceException("Provided inference is not available for this account ($code).", httpStatus = HttpStatusCodes.FORBIDDEN)

    /** 403 `key_not_provisioned`: per-user cloud key is not ready yet. */
    class KeyNotProvisioned :
        ProvidedInferenceException("Provided inference key is not provisioned yet.", httpStatus = HttpStatusCodes.FORBIDDEN)

    /** 402 `allowance_exhausted`: monthly inference allowance spent. */
    class AllowanceExhausted :
        ProvidedInferenceException("Monthly inference allowance exhausted.", httpStatus = HttpStatusCodes.PAYMENT_REQUIRED)

    /** 429 `rate_limited`. */
    class RateLimited(retryAfterMs: Long? = null) :
        ProvidedInferenceException(
            "Provided inference rate limit exceeded. Please try again later.",
            httpStatus = HttpStatusCodes.TOO_MANY_REQUESTS,
            retryAfterMs = retryAfterMs,
        )

    /** Stream ended (EOF/IO) before a terminal chunk; transient, retryable. */
    class StreamEndedUnexpectedly(cause: Throwable? = null) :
        ProvidedInferenceException(
            "Model stream ended unexpectedly without finish signal (provider=PROVIDED)",
            cause,
            null,
        )

    /** Any other non-2xx proxy/upstream error, kept distinct by status+code. */
    class Upstream(
        val status: Int,
        val code: String,
        retryAfterMs: Long? = null,
        val detail: String? = null,
    ) :
        ProvidedInferenceException(
            "Provided inference upstream error (status=$status, code=$code)." +
                (detail?.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""),
            httpStatus = status,
            retryAfterMs = retryAfterMs,
        )

}
