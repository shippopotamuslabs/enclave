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
    fun `signed-in not entitled user enters the app on the docgen path`() {
        assertEquals(
            EntitlementGateDisposition.Admit,
            entitlementGateDisposition(AccountPresence.SignedIn, EntitlementState.NotEntitled, true),
        )
    }

    @Test
    fun `signed-in checking entitlement loads instead of paywall`() {
        assertEquals(
            EntitlementGateDisposition.Loading,
            entitlementGateDisposition(AccountPresence.SignedIn, EntitlementState.Checking, true),
        )
    }

    @Test
    fun `signed-in failed entitlement check enters the app instead of hanging on startup`() {
        assertEquals(
            EntitlementGateDisposition.Admit,
            entitlementGateDisposition(AccountPresence.SignedIn, EntitlementState.Error, true),
        )
    }

    @Test
    fun `checking entitlement loads even before account presence settles`() {
        assertEquals(
            EntitlementGateDisposition.Loading,
            entitlementGateDisposition(AccountPresence.NoAccount, EntitlementState.Checking, true),
        )
    }

    @Test
    fun `checking entitlement loads even when onboarding is incomplete`() {
        assertEquals(
            EntitlementGateDisposition.Loading,
            entitlementGateDisposition(AccountPresence.SignedIn, EntitlementState.Checking, false),
        )
    }

    @Test
    fun `downstream entitlement error routes unauthenticated to sign-in and authenticated to subscribe`() {
        assertEquals(
            EntitlementRouteTarget.SignIn,
            routeForEntitlementError(ENTITLEMENT_REQUIRED_ERROR_CODE, isAuthenticated = false),
        )
        assertEquals(
            EntitlementRouteTarget.Subscribe,
            routeForEntitlementError(ENTITLEMENT_REQUIRED_ERROR_CODE, isAuthenticated = true),
        )
        assertEquals(
            EntitlementRouteTarget.SignIn,
            routeForEntitlementError(UNAUTHENTICATED_ERROR_CODE, isAuthenticated = true),
        )
        assertEquals(
            EntitlementRouteTarget.SignIn,
            routeForEntitlementDenial(EntitlementDenial.Unauthenticated, isAuthenticated = true),
        )
        assertEquals(
            EntitlementRouteTarget.Subscribe,
            routeForEntitlementDenial(EntitlementDenial.SubscriptionRequired, isAuthenticated = true),
        )
        assertEquals(
            null,
            routeForEntitlementError("rate_limited", isAuthenticated = true),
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
