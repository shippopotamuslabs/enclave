package com.browntowndev.enclave.domain.model.entitlement

import com.browntowndev.enclave.domain.model.auth.AccountPresence

const val ENTITLEMENT_REQUIRED_ERROR_CODE = "entitlement_required"

enum class EntitlementGateDisposition {
    Bypass,
    Loading,
    Error,
    Paywall,
    Admit,
}

enum class EntitlementRouteTarget {
    SignIn,
    Subscribe,
}

fun entitlementGateDisposition(
    presence: AccountPresence,
    entitlement: EntitlementState,
    onboardingCompleted: Boolean,
): EntitlementGateDisposition {
    if (!onboardingCompleted) return EntitlementGateDisposition.Bypass
    if (presence == AccountPresence.NoAccount) return EntitlementGateDisposition.Bypass
    return when (entitlement) {
        is EntitlementState.Entitled -> EntitlementGateDisposition.Admit
        EntitlementState.NotEntitled -> EntitlementGateDisposition.Paywall
        EntitlementState.Error -> EntitlementGateDisposition.Error
        EntitlementState.Checking,
        EntitlementState.SignedOut,
        -> EntitlementGateDisposition.Loading
    }
}

/**
 * Single routing rule for downstream entitlement denials from metered functions.
 * Unauthenticated callers go to sign-in; authenticated callers go to subscribe.
 */
fun routeForEntitlementError(
    errorCode: String?,
    isAuthenticated: Boolean,
): EntitlementRouteTarget? =
    if (errorCode != ENTITLEMENT_REQUIRED_ERROR_CODE) {
        null
    } else if (isAuthenticated) {
        EntitlementRouteTarget.Subscribe
    } else {
        EntitlementRouteTarget.SignIn
    }
