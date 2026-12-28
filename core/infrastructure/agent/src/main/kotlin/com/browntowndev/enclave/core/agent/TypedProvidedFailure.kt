package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.error.HttpStatusCodes
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ModelApiTransportHeuristics

/**
 * Structured-field reading for typed [ProvidedInferenceException] failures
 * (ENC-1191): the server code, retry class, and `Retry-After` delay the
 * HTTP edge captured, so [ModelTurnFailureClassifier] never re-derives a
 * failure's name from its message text.
 */
internal object TypedProvidedFailure {
    fun find(error: Throwable): ProvidedInferenceException? =
        generateSequence(error) { it.cause }.filterIsInstance<ProvidedInferenceException>().firstOrNull()

    fun providerCode(error: ProvidedInferenceException): String? =
        when (error) {
            is ProvidedInferenceException.RateLimited -> "rate_limited"
            is ProvidedInferenceException.KeyNotProvisioned -> "key_not_provisioned"
            is ProvidedInferenceException.Unauthenticated -> "unauthenticated"
            is ProvidedInferenceException.AllowanceExhausted -> "allowance_exhausted"
            is ProvidedInferenceException.EntitlementRequired -> error.code
            is ProvidedInferenceException.Upstream -> error.code.ifBlank { null }
            is ProvidedInferenceException.StreamEndedUnexpectedly -> null
        }

    fun errorClass(
        error: ProvidedInferenceException,
        httpStatus: Int?,
    ): FfiModelApiErrorClass =
        when (error) {
            is ProvidedInferenceException.RateLimited,
            is ProvidedInferenceException.StreamEndedUnexpectedly,
            -> FfiModelApiErrorClass.TRANSIENT
            is ProvidedInferenceException.Unauthenticated,
            is ProvidedInferenceException.KeyNotProvisioned,
            is ProvidedInferenceException.EntitlementRequired,
            is ProvidedInferenceException.AllowanceExhausted,
            -> FfiModelApiErrorClass.PERMANENT
            is ProvidedInferenceException.Upstream ->
                // Explicit server codes win over HTTP status (ENC-1191 chomp):
                // a permanent code paired with 429 (BYOK-mode Upstream) must
                // not become transient via the 429 shortcut.
                if (error.code in PERMANENT_UPSTREAM_CODES) {
                    FfiModelApiErrorClass.PERMANENT
                } else if ((error.code == "rate_limited" || httpStatus == HttpStatusCodes.TOO_MANY_REQUESTS) ||
                    ModelApiTransportHeuristics.shouldRetryModelApiFailure(
                        error = error,
                        normalizedMessage = error.message.orEmpty().lowercase(),
                        httpStatus = httpStatus,
                    )
                ) {
                    FfiModelApiErrorClass.TRANSIENT
                } else {
                    FfiModelApiErrorClass.PERMANENT
                }
        }

    fun retryAfterMs(error: ProvidedInferenceException): ULong? =
        error.retryAfterMs?.takeIf { it >= 0 }?.toULong()

    private val PERMANENT_UPSTREAM_CODES =
        setOf(
            "unauthenticated",
            "allowance_exceeded",
            "allowance_exhausted",
            "provided_key_not_provisioned",
            "key_not_provisioned",
            "entitlement_required",
        )
}
