package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OtelSdkInitializerHeaderDecisionTest {
    @Test
    fun `gate off withholds Authorization header and reports GATE_OFF`() {
        val decision =
            resolveExportHeaders(
                gateEnabled = false,
                entitlement = EntitlementState.Entitled(),
                authorizationHeader = "Bearer secret-jwt",
            )

        assertTrue(decision.headers.isEmpty())
        assertEquals(OtelExportHeaderReason.GATE_OFF, decision.reason)
        assertEquals("Entitled", decision.entitlementLabel)
        assertTrue(decision.tokenCached)
        assertFalse(decision.formatForLog().contains("secret-jwt"))
    }

    @Test
    fun `not entitled withholds Authorization header and reports NOT_ENTITLED`() {
        val decision =
            resolveExportHeaders(
                gateEnabled = true,
                entitlement = EntitlementState.NotEntitled,
                authorizationHeader = "Bearer secret-jwt",
            )

        assertTrue(decision.headers.isEmpty())
        assertEquals(OtelExportHeaderReason.NOT_ENTITLED, decision.reason)
        assertEquals("NotEntitled", decision.entitlementLabel)
        assertTrue(decision.tokenCached)
        assertFalse(decision.formatForLog().contains("secret-jwt"))
    }

    @Test
    fun `empty token cache withholds Authorization header and reports CACHE_EMPTY`() {
        val decision =
            resolveExportHeaders(
                gateEnabled = true,
                entitlement = EntitlementState.Entitled(),
                authorizationHeader = null,
            )

        assertTrue(decision.headers.isEmpty())
        assertEquals(OtelExportHeaderReason.CACHE_EMPTY, decision.reason)
        assertEquals("Entitled", decision.entitlementLabel)
        assertFalse(decision.tokenCached)
    }

    @Test
    fun `willAttachExportHeader matches the withhold table`() {
        assertFalse(willAttachExportHeader(gateEnabled = false, entitlement = EntitlementState.Entitled()))
        assertFalse(willAttachExportHeader(gateEnabled = true, entitlement = EntitlementState.NotEntitled))
        assertTrue(willAttachExportHeader(gateEnabled = true, entitlement = EntitlementState.Entitled()))
        assertTrue(willAttachExportHeader(gateEnabled = true, entitlement = EntitlementState.Checking))
        assertTrue(willAttachExportHeader(gateEnabled = true, entitlement = EntitlementState.Error))
        assertTrue(willAttachExportHeader(gateEnabled = true, entitlement = EntitlementState.SignedOut))
    }

    @Test
    fun `opted in entitled cached token attaches Authorization without leaking token in log`() {
        val decision =
            resolveExportHeaders(
                gateEnabled = true,
                entitlement = EntitlementState.Entitled(),
                authorizationHeader = "Bearer secret-jwt",
            )

        assertEquals(mapOf("Authorization" to "Bearer secret-jwt"), decision.headers)
        assertEquals(OtelExportHeaderReason.TOKEN_ATTACHED, decision.reason)
        assertEquals("Entitled", decision.entitlementLabel)
        assertTrue(decision.tokenCached)
        assertFalse(decision.formatForLog().contains("secret-jwt"))
    }
}
