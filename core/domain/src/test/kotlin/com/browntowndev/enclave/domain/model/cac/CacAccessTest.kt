package com.browntowndev.enclave.domain.model.cac

import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CacAccessTest {
    @Test
    fun `entitled users get live CAC`() {
        assertEquals(CacAccess.Live, EntitlementState.Entitled().toCacAccess())
    }

    @Test
    fun `signed-in unentitled users hit the paywall`() {
        assertEquals(CacAccess.Paywall, EntitlementState.NotEntitled.toCacAccess())
    }

    @Test
    fun `signed-out and unknown entitlement hide CAC`() {
        assertEquals(CacAccess.Hidden, EntitlementState.SignedOut.toCacAccess())
        assertEquals(CacAccess.Hidden, EntitlementState.Checking.toCacAccess())
        assertEquals(CacAccess.Hidden, EntitlementState.Error.toCacAccess())
    }
}
