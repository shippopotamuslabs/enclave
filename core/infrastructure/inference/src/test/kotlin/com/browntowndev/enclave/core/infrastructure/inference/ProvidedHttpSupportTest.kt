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
}
