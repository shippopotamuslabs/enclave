package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModelTurnFailureClassifierTest {
    @Test
    fun `MAR-K-01 openrouter idle timeout is transient`() {
        val error =
            RuntimeException(
                "SseException: 200: Upstream idle timeout exceeded " +
                    "{code=502, message=Upstream idle timeout exceeded, error_type=provider_unavailable}",
            )

        val report = ModelTurnFailureClassifier.classify(error, partialOutputChars = 1200)

        assertEquals(FfiModelApiErrorClass.TRANSIENT, report.errorClass)
        assertEquals(502.toUShort(), report.httpStatus)
        assertTrue(report.hadPartialOutput)
        assertEquals(1200u, report.partialOutputChars)
    }

    @Test
    fun `MAR-K-02 invalid api key is permanent`() {
        val error = RuntimeException("HTTP 401: Invalid API key")

        val report = ModelTurnFailureClassifier.classify(error, partialOutputChars = 0)

        assertEquals(FfiModelApiErrorClass.PERMANENT, report.errorClass)
        assertEquals(401.toUShort(), report.httpStatus)
        assertFalse(report.hadPartialOutput)
    }

    @Test
    fun `MAR-K-03 rate limit is transient`() {
        val error = RuntimeException("HTTP 429: Rate limit exceeded retry-after=5000")

        val report = ModelTurnFailureClassifier.classify(error, partialOutputChars = 0)

        assertEquals(FfiModelApiErrorClass.TRANSIENT, report.errorClass)
        assertEquals(429.toUShort(), report.httpStatus)
        assertEquals(5000uL, report.retryAfterMs)
    }

    @Test
    fun `MAR-K-05 http 408 is transient`() {
        val report =
            ModelTurnFailureClassifier.classify(
                RuntimeException("HTTP 408: Request Timeout"),
                partialOutputChars = 0,
            )

        assertEquals(FfiModelApiErrorClass.TRANSIENT, report.errorClass)
        assertEquals(408.toUShort(), report.httpStatus)
    }

    @Test
    fun `MAR-K-06 illegal state failure is permanent`() {
        val report =
            ModelTurnFailureClassifier.classify(
                IllegalStateException("Unexpected serializer state"),
                partialOutputChars = 0,
            )

        assertEquals(FfiModelApiErrorClass.PERMANENT, report.errorClass)
    }

    @Test
    fun `chat template illegal state failure is permanent`() {
        val report =
            ModelTurnFailureClassifier.classify(
                RuntimeException(
                    "Model turn failed",
                    IllegalStateException(
                        "Model chat template is unsupported; refusing to apply a model-specific manual fallback",
                    ),
                ),
                partialOutputChars = 0,
            )

        assertEquals(FfiModelApiErrorClass.PERMANENT, report.errorClass)
    }

    @Test
    fun `typed rate limited propagates server code status and Retry-After`() {
        val report =
            ModelTurnFailureClassifier.classify(
                ProvidedInferenceException.RateLimited(retryAfterMs = 30_000L),
                partialOutputChars = 0,
            )

        assertEquals(FfiModelApiErrorClass.TRANSIENT, report.errorClass)
        assertEquals(429.toUShort(), report.httpStatus)
        assertEquals("rate_limited", report.providerCode)
        assertEquals(30_000uL, report.retryAfterMs)
        assertTrue(report.message.contains("rate_limited"), report.message)
        assertFalse(report.message.contains("key_not_provisioned"), report.message)
    }

    @Test
    fun `typed rate limited without Retry-After gets the backoff floor`() {
        val report =
            ModelTurnFailureClassifier.classify(
                ProvidedInferenceException.RateLimited(),
                partialOutputChars = 0,
            )

        assertEquals(FfiModelApiErrorClass.TRANSIENT, report.errorClass)
        assertEquals(429.toUShort(), report.httpStatus)
        assertEquals("rate_limited", report.providerCode)
        assertEquals(5_000uL, report.retryAfterMs)
    }

    @Test
    fun `typed key not provisioned is permanent and keeps its own code`() {
        val report =
            ModelTurnFailureClassifier.classify(
                ProvidedInferenceException.KeyNotProvisioned(),
                partialOutputChars = 0,
            )

        assertEquals(FfiModelApiErrorClass.PERMANENT, report.errorClass)
        assertEquals(403.toUShort(), report.httpStatus)
        assertEquals("key_not_provisioned", report.providerCode)
        assertNull(report.retryAfterMs)
        assertFalse(report.message.contains("rate_limited"), report.message)
    }

    @Test
    fun `typed upstream rate limited code cannot become key not provisioned`() {
        val report =
            ModelTurnFailureClassifier.classify(
                ProvidedInferenceException.Upstream(429, "rate_limited", retryAfterMs = 12_000L),
                partialOutputChars = 0,
            )

        assertEquals(FfiModelApiErrorClass.TRANSIENT, report.errorClass)
        assertEquals(429.toUShort(), report.httpStatus)
        assertEquals("rate_limited", report.providerCode)
        assertEquals(12_000uL, report.retryAfterMs)
    }

    @Test
    fun `wrapped typed rate limited is found through the cause chain`() {
        val report =
            ModelTurnFailureClassifier.classify(
                RuntimeException("turn failed", ProvidedInferenceException.RateLimited(retryAfterMs = 7_500L)),
                partialOutputChars = 0,
            )

        assertEquals(FfiModelApiErrorClass.TRANSIENT, report.errorClass)
        assertEquals(429.toUShort(), report.httpStatus)
        assertEquals("rate_limited", report.providerCode)
        assertEquals(7_500uL, report.retryAfterMs)
    }

    @Test
    fun `typed upstream permanent code with 429 stays permanent`() {
        val allowance =
            ModelTurnFailureClassifier.classify(
                ProvidedInferenceException.Upstream(429, "allowance_exceeded"),
                partialOutputChars = 0,
            )
        assertEquals(FfiModelApiErrorClass.PERMANENT, allowance.errorClass)
        assertEquals("allowance_exceeded", allowance.providerCode)
        assertNull(allowance.retryAfterMs)
        assertFalse(allowance.message.contains("no server Retry-After"), allowance.message)

        val unauthenticated =
            ModelTurnFailureClassifier.classify(
                ProvidedInferenceException.Upstream(429, "unauthenticated"),
                partialOutputChars = 0,
            )
        assertEquals(FfiModelApiErrorClass.PERMANENT, unauthenticated.errorClass)
        assertEquals("unauthenticated", unauthenticated.providerCode)
    }

    @Test
    fun `typed provided model not found is permanent at any status and keeps its code`() {
        // ENC-1305: an explicit terminal server code wins over HTTP status —
        // a 500 pairing must not turn provided_model_not_found transient.
        val report =
            ModelTurnFailureClassifier.classify(
                ProvidedInferenceException.Upstream(500, "provided_model_not_found"),
                partialOutputChars = 0,
            )

        assertEquals(FfiModelApiErrorClass.PERMANENT, report.errorClass)
        assertEquals("provided_model_not_found", report.providerCode)
        assertEquals(500.toUShort(), report.httpStatus)
    }

    @Test
    fun `typed explicit zero Retry-After wins without the floor`() {
        val report =
            ModelTurnFailureClassifier.classify(
                ProvidedInferenceException.RateLimited(retryAfterMs = 0L),
                partialOutputChars = 0,
            )

        assertEquals(0uL, report.retryAfterMs)
        assertFalse(report.message.contains("no server Retry-After"), report.message)
    }

    @Test
    fun `typed absent Retry-After does not fall back to message token`() {
        val report =
            ModelTurnFailureClassifier.classify(
                RuntimeException("retry_after=9999", ProvidedInferenceException.RateLimited()),
                partialOutputChars = 0,
            )

        assertEquals(5_000uL, report.retryAfterMs)
    }

    @Test
    fun `MAR-K-07 interrupted io stream failed is transient with partial output`() {
        val root = java.io.InterruptedIOException("Stream failed")
        val error = RuntimeException("Stream failed", root)

        val report = ModelTurnFailureClassifier.classify(error, partialOutputChars = 842)

        assertEquals(FfiModelApiErrorClass.TRANSIENT, report.errorClass)
        assertTrue(report.hadPartialOutput)
        assertEquals(842u, report.partialOutputChars)
        assertTrue(report.message.contains("InterruptedIOException"))
        assertTrue(report.message.contains("Stream failed"))
    }
}
