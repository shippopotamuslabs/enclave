package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ProvidedHttpSupportTest {
    @Test
    fun `explicit code takes precedence over HTTP status`() {
        assertEquals(ProvidedHttpErrorKind.UPSTREAM, ProvidedHttpErrorKind.from(401, "provided_upstream_error"))
        assertEquals(ProvidedHttpErrorKind.UPSTREAM, ProvidedHttpErrorKind.from(402, "provided_upstream_error"))
        assertEquals(ProvidedHttpErrorKind.UPSTREAM, ProvidedHttpErrorKind.from(403, "provided_upstream_error"))
        assertEquals(ProvidedHttpErrorKind.UPSTREAM, ProvidedHttpErrorKind.from(429, "provided_upstream_error"))
        assertEquals(ProvidedHttpErrorKind.ALLOWANCE_EXHAUSTED, ProvidedHttpErrorKind.from(500, "allowance_exceeded"))
        assertEquals(ProvidedHttpErrorKind.ALLOWANCE_EXHAUSTED, ProvidedHttpErrorKind.from(500, "allowance_exhausted"))
        assertEquals(ProvidedHttpErrorKind.KEY_NOT_PROVISIONED, ProvidedHttpErrorKind.from(500, "provided_key_not_provisioned"))
        assertEquals(ProvidedHttpErrorKind.KEY_NOT_PROVISIONED, ProvidedHttpErrorKind.from(500, "key_not_provisioned"))
    }

    @Test
    fun `blank code falls back to HTTP status for non-chat clients`() {
        assertEquals(ProvidedHttpErrorKind.UNAUTHENTICATED, ProvidedHttpErrorKind.from(401, ""))
        assertEquals(ProvidedHttpErrorKind.ALLOWANCE_EXHAUSTED, ProvidedHttpErrorKind.from(402, ""))
        assertEquals(ProvidedHttpErrorKind.ENTITLEMENT_REQUIRED, ProvidedHttpErrorKind.from(403, ""))
        assertEquals(ProvidedHttpErrorKind.RATE_LIMITED, ProvidedHttpErrorKind.from(429, ""))
        assertEquals(ProvidedHttpErrorKind.UPSTREAM, ProvidedHttpErrorKind.from(502, ""))
        assertNull(ProvidedHttpErrorKind.fromCode("provided_upstream_error"))
    }

    @Test
    fun `mapProxyErrorByCode isolates Provided-only codes from BYOK`() {
        assertTrue(
            mapProxyErrorByCode(402, "allowance_exceeded", "provided_upstream_error", includeProvidedOnlyCodes = true)
                is ProvidedInferenceException.AllowanceExhausted,
        )
        assertTrue(
            mapProxyErrorByCode(403, "provided_key_not_provisioned", "provided_upstream_error", includeProvidedOnlyCodes = true)
                is ProvidedInferenceException.KeyNotProvisioned,
        )
        val byokAllowance =
            mapProxyErrorByCode(402, "allowance_exceeded", "byok_upstream_error", includeProvidedOnlyCodes = false)
        assertTrue(byokAllowance is ProvidedInferenceException.Upstream)
        assertEquals("allowance_exceeded", (byokAllowance as ProvidedInferenceException.Upstream).code)
        val byokKey =
            mapProxyErrorByCode(403, "provided_key_not_provisioned", "byok_upstream_error", includeProvidedOnlyCodes = false)
        assertTrue(byokKey is ProvidedInferenceException.Upstream)
        assertEquals("provided_key_not_provisioned", (byokKey as ProvidedInferenceException.Upstream).code)
        val blank =
            mapProxyErrorByCode(401, "", "byok_upstream_error", includeProvidedOnlyCodes = false)
        assertTrue(blank is ProvidedInferenceException.Upstream)
        assertEquals("byok_upstream_error", (blank as ProvidedInferenceException.Upstream).code)
    }

    @Test
    fun `mapProxyErrorByCode carries Retry-After onto the rate limited error only`() {
        val rateLimited =
            mapProxyErrorByCode(429, "rate_limited", "provided_upstream_error", includeProvidedOnlyCodes = true, retryAfterMs = 30_000L)
        assertTrue(rateLimited is ProvidedInferenceException.RateLimited)
        assertEquals(30_000L, rateLimited.retryAfterMs)
        val keyNotProvisioned =
            mapProxyErrorByCode(403, "provided_key_not_provisioned", "provided_upstream_error", includeProvidedOnlyCodes = true, retryAfterMs = 30_000L)
        assertTrue(keyNotProvisioned is ProvidedInferenceException.KeyNotProvisioned)
        assertNull(keyNotProvisioned.retryAfterMs)
    }

    @Test
    fun `parseRetryAfterMs parses delay seconds`() {
        assertEquals(30_000L, parseRetryAfterMs("30", nowMs = 0L))
        assertEquals(0L, parseRetryAfterMs("0", nowMs = 0L))
        assertNull(parseRetryAfterMs("-1", nowMs = 0L))
    }

    @Test
    fun `parseRetryAfterMs parses http date`() {
        // Wed, 01 Jan 2025 00:00:30 GMT is 30s after the epoch-minute base below.
        val nowMs = 1_735_689_600_000L
        assertEquals(30_000L, parseRetryAfterMs("Wed, 01 Jan 2025 00:00:30 GMT", nowMs = nowMs))
        assertEquals(0L, parseRetryAfterMs("Wed, 01 Jan 2025 00:00:00 GMT", nowMs = nowMs))
    }

    @Test
    fun `parseRetryAfterMs saturates huge delay seconds instead of wrapping`() {
        assertEquals(9_223_372_036_854_775_000L, parseRetryAfterMs("9223372036854775807", nowMs = 0L))
        assertEquals(9_223_372_036_854_775_000L, parseRetryAfterMs("10000000000000000", nowMs = 0L))
    }

    @Test
    fun `parseRetryAfterMs parses RFC 850 and asctime http dates`() {
        // 1994-11-06 08:49:37 GMT is epoch second 784111777.
        val nowMs = 784_111_777_000L - 30_000L
        assertEquals(30_000L, parseRetryAfterMs("Sunday, 06-Nov-94 08:49:37 GMT", nowMs = nowMs))
        assertEquals(30_000L, parseRetryAfterMs("Sun Nov  6 08:49:37 1994", nowMs = nowMs))
    }

    @Test
    fun `parseRetryAfterMs rejects blank and garbage values`() {
        assertNull(parseRetryAfterMs(null, nowMs = 0L))
        assertNull(parseRetryAfterMs("  ", nowMs = 0L))
        assertNull(parseRetryAfterMs("soon", nowMs = 0L))
    }
}
