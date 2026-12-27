package com.browntowndev.enclave.domain.model.error

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Each subtype owns its HTTP status (ENC-1168); Upstream carries its own. */
class ProvidedInferenceExceptionTest {
    @Test
    fun `subtypes carry their http status`() {
        assertEquals(401, ProvidedInferenceException.Unauthenticated().httpStatus)
        assertEquals(403, ProvidedInferenceException.EntitlementRequired("entitlement_required").httpStatus)
        assertEquals(403, ProvidedInferenceException.KeyNotProvisioned().httpStatus)
        assertEquals(402, ProvidedInferenceException.AllowanceExhausted().httpStatus)
        assertEquals(429, ProvidedInferenceException.RateLimited().httpStatus)
        assertEquals(503, ProvidedInferenceException.Upstream(503, "boom").httpStatus)
    }

    @Test
    fun `rate limited and upstream carry the server Retry-After`() {
        assertEquals(30_000L, ProvidedInferenceException.RateLimited(retryAfterMs = 30_000L).retryAfterMs)
        assertEquals(12_000L, ProvidedInferenceException.Upstream(429, "rate_limited", retryAfterMs = 12_000L).retryAfterMs)
        assertNull(ProvidedInferenceException.RateLimited().retryAfterMs)
        assertNull(ProvidedInferenceException.KeyNotProvisioned().retryAfterMs)
    }

    @Test
    fun `stream ended unexpectedly carries no http status`() {
        assertNull(ProvidedInferenceException.StreamEndedUnexpectedly().httpStatus)
    }
}
