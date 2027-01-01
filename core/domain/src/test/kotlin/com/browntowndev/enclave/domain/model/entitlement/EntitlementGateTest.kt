package com.browntowndev.enclave.domain.model.entitlement

import com.browntowndev.enclave.domain.model.auth.AccountPresence
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

class EntitlementGateTest {
    // Incomplete onboarding: every presence/entitlement combination keeps
    // the onboarding flow reachable inside the nav graph (ENC-1450).

    @ParameterizedTest(name = "presence={0} entitlement={1} bypasses while onboarding is incomplete")
    @MethodSource("incompleteOnboardingCases")
    fun `incomplete onboarding bypasses for every presence and entitlement`(
        presence: AccountPresence,
        entitlement: EntitlementState,
    ) {
        assertEquals(
            EntitlementGateDisposition.Bypass,
            entitlementGateDisposition(presence, entitlement, false),
        )
    }

    // Completed onboarding, SignedIn presence: only Entitled admits.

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
    fun `signed-in checking entitlement loads instead of paywall`() {
        assertEquals(
            EntitlementGateDisposition.Loading,
            entitlementGateDisposition(AccountPresence.SignedIn, EntitlementState.Checking, true),
        )
    }

    @Test
    fun `signed-in failed entitlement check shows error instead of paywall`() {
        assertEquals(
            EntitlementGateDisposition.Error,
            entitlementGateDisposition(AccountPresence.SignedIn, EntitlementState.Error, true),
        )
    }

    @Test
    fun `signed-in signed-out entitlement routes to sign-in instead of loading`() {
        assertEquals(
            EntitlementGateDisposition.SignIn,
            entitlementGateDisposition(AccountPresence.SignedIn, EntitlementState.SignedOut, true),
        )
    }

    // Completed onboarding, NoAccount presence: never admitted (ENC-1450).
    // Checking still holds; every settled verdict routes to sign-in.

    @Test
    fun `no account completed routes to sign-in even when entitled`() {
        assertEquals(
            EntitlementGateDisposition.SignIn,
            entitlementGateDisposition(AccountPresence.NoAccount, EntitlementState.Entitled(), true),
        )
    }

    @Test
    fun `no account completed routes to sign-in instead of bypass when not entitled`() {
        assertEquals(
            EntitlementGateDisposition.SignIn,
            entitlementGateDisposition(AccountPresence.NoAccount, EntitlementState.NotEntitled, true),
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
    fun `no account completed routes to sign-in instead of error when the check failed`() {
        assertEquals(
            EntitlementGateDisposition.SignIn,
            entitlementGateDisposition(AccountPresence.NoAccount, EntitlementState.Error, true),
        )
    }

    @Test
    fun `no account completed with signed-out entitlement routes to sign-in`() {
        assertEquals(
            EntitlementGateDisposition.SignIn,
            entitlementGateDisposition(AccountPresence.NoAccount, EntitlementState.SignedOut, true),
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

    companion object {
        @JvmStatic
        fun incompleteOnboardingCases(): Stream<Arguments> =
            AccountPresence.entries.flatMap { presence ->
                listOf<EntitlementState>(
                    EntitlementState.Entitled(),
                    EntitlementState.NotEntitled,
                    EntitlementState.Checking,
                    EntitlementState.Error,
                    EntitlementState.SignedOut,
                ).map { entitlement -> Arguments.of(presence, entitlement) }
            }.stream()
    }
}
