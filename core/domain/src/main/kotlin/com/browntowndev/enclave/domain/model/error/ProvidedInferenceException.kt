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
) : InferenceException(message, cause) {
    /** 401 `unauthenticated`: missing, bad, or revoked Firebase ID token. */
    class Unauthenticated(cause: Throwable? = null) :
        ProvidedInferenceException("Provided inference requires a valid signed-in session.", cause)

    /** 403 `entitlement_required`. */
    class EntitlementRequired(val code: String) :
        ProvidedInferenceException("Provided inference is not available for this account ($code).")

    /** `key_not_provisioned`: per-user cloud key is not ready yet. */
    class KeyNotProvisioned :
        ProvidedInferenceException("Provided inference key is not provisioned yet.")

    /** 402 `allowance_exhausted`: monthly inference allowance spent. */
    class AllowanceExhausted :
        ProvidedInferenceException("Monthly inference allowance exhausted.")

    /** 429 `rate_limited`. */
    class RateLimited :
        ProvidedInferenceException("Provided inference rate limit exceeded. Please try again later.")

    /** Stream ended (EOF/IO) before a terminal chunk; transient, retryable. */
    class StreamEndedUnexpectedly(cause: Throwable? = null) :
        ProvidedInferenceException(
            "Model stream ended unexpectedly without finish signal (provider=PROVIDED)",
            cause,
        )

    /** Any other non-2xx proxy/upstream error, kept distinct by status+code. */
    class Upstream(val status: Int, val code: String) :
        ProvidedInferenceException("Provided inference upstream error (status=$status, code=$code).")
}
