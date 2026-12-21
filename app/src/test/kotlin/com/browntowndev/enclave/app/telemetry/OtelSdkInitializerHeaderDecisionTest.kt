package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OtelSdkInitializerHeaderDecisionTest {
    @Test
    fun `gate off withholds Authorization header and reports gate_off`() {
        val (headers, decision) =
            resolveExportHeaders(
                gateEnabled = false,
                entitlement = EntitlementState.Entitled(),
                authorizationHeader = "Bearer secret-jwt",
            )

        assertTrue(headers.isEmpty())
        assertEquals("gate_off(entitlement=Entitled,tokenCached=true)", decision)
        assertFalse(decision.contains("secret-jwt"))
    }

    @Test
    fun `not entitled withholds Authorization header and reports not_entitled`() {
        val (headers, decision) =
            resolveExportHeaders(
                gateEnabled = true,
                entitlement = EntitlementState.NotEntitled,
                authorizationHeader = "Bearer secret-jwt",
            )

        assertTrue(headers.isEmpty())
        assertEquals("not_entitled(entitlement=NotEntitled,tokenCached=true)", decision)
        assertFalse(decision.contains("secret-jwt"))
    }

    @Test
    fun `empty token cache withholds Authorization header and reports cache_empty`() {
        val (headers, decision) =
            resolveExportHeaders(
                gateEnabled = true,
                entitlement = EntitlementState.Entitled(),
                authorizationHeader = null,
            )

        assertTrue(headers.isEmpty())
        assertEquals("cache_empty(entitlement=Entitled,tokenCached=false)", decision)
    }

    @Test
    fun `opted in entitled cached token attaches Authorization without leaking token in decision`() {
        val (headers, decision) =
            resolveExportHeaders(
                gateEnabled = true,
                entitlement = EntitlementState.Entitled(),
                authorizationHeader = "Bearer secret-jwt",
            )

        assertEquals(mapOf("Authorization" to "Bearer secret-jwt"), headers)
        assertEquals("token_attached(entitlement=Entitled,tokenCached=true)", decision)
        assertFalse(decision.contains("secret-jwt"))
    }
}
