package com.browntowndev.enclave.domain.model.entitlement

import com.browntowndev.enclave.domain.model.auth.AccountPresence
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class EntitlementGateTest {
    @Test
    fun `no account bypasses the gate even when not entitled`() {
        assertEquals(
            EntitlementGateDisposition.Bypass,
            entitlementGateDisposition(AccountPresence.NoAccount, EntitlementState.NotEntitled, true),
        )
    }

    @Test
    fun `unfinished onboarding bypasses the gate for signed-in users`() {
        assertEquals(
            EntitlementGateDisposition.Bypass,
            entitlementGateDisposition(AccountPresence.SignedIn, EntitlementState.NotEntitled, false),
        )
    }

    @Test
    fun `signed-in entitled user is admitted`() {
        assertEquals(
            EntitlementGateDisposition.Admit,
            entitlementGateDisposition(AccountPresence.SignedIn, EntitlementState.Entitled(), true),
        )
    }

    @Test
    fun `signed-in not entitled user sees the paywall`() {
        assertEquals(
            EntitlementGateDisposition.Paywall,
            entitlementGateDisposition(AccountPresence.SignedIn, EntitlementState.NotEntitled, true),
        )
    }

    @Test
    fun `signed-in unknown entitlement loads instead of paywall`() {
        assertEquals(
            EntitlementGateDisposition.Loading,
            entitlementGateDisposition(AccountPresence.SignedIn, EntitlementState.Unknown, true),
        )
    }

    @Test
    fun `signed-in signed-out entitlement loads instead of paywall`() {
        assertEquals(
            EntitlementGateDisposition.Loading,
            entitlementGateDisposition(AccountPresence.SignedIn, EntitlementState.SignedOut, true),
        )
    }
}
