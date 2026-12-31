package com.browntowndev.enclave.domain.model.entitlement

import com.browntowndev.enclave.domain.model.auth.AccountPresence

const val ENTITLEMENT_REQUIRED_ERROR_CODE = "entitlement_required"
const val UNAUTHENTICATED_ERROR_CODE = "unauthenticated"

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

sealed interface EntitlementDenial {
    data object SubscriptionRequired : EntitlementDenial

    data object Unauthenticated : EntitlementDenial
}

fun entitlementGateDisposition(
    presence: AccountPresence,
    entitlement: EntitlementState,
    onboardingCompleted: Boolean,
): EntitlementGateDisposition {
    // ENC-1342: a transient Checking state holds the startup screen for every
    // presence/onboarding combination. The bypass shortcuts must not attach
    // the nav graph while the first check is in flight: cold-start defaults
    // can report NoAccount / onboarding incomplete before persisted values
    // load, and a turn sent in that window used to pin the removed document path.
    if (entitlement == EntitlementState.Checking) return EntitlementGateDisposition.Loading
    if (!onboardingCompleted) return EntitlementGateDisposition.Bypass
    if (presence == AccountPresence.NoAccount) return EntitlementGateDisposition.Bypass
    // Sean's rule (Dec 30 clarification, ENC-1342): the paywall (NotEntitled)
    // and error (Error) screens still gate entry. Only CAC availability must
    // never block an entitled user, so Entitled admits here regardless of CAC.
    // The gate inputs carry no CAC-reachability signal: Entitled comes from
    // the checkEntitlement verdict alone, and CAC reachability only picks
    // the document path at turn preparation.
    return when (entitlement) {
        is EntitlementState.Entitled -> EntitlementGateDisposition.Admit
        EntitlementState.NotEntitled -> EntitlementGateDisposition.Paywall
        EntitlementState.Error -> EntitlementGateDisposition.Error
        EntitlementState.SignedOut -> EntitlementGateDisposition.Loading
        EntitlementState.Checking -> EntitlementGateDisposition.Loading
    }
}

/**
 * Single routing rule for typed downstream entitlement/auth denials.
 * Explicit [EntitlementDenial.Unauthenticated] always routes to sign-in even if
 * local auth state still appears signed in (e.g. revoked/expired ID token).
 */
fun routeForEntitlementDenial(
    denial: EntitlementDenial,
    isAuthenticated: Boolean,
): EntitlementRouteTarget =
    when (denial) {
        EntitlementDenial.Unauthenticated -> EntitlementRouteTarget.SignIn
        EntitlementDenial.SubscriptionRequired ->
            if (isAuthenticated) EntitlementRouteTarget.Subscribe else EntitlementRouteTarget.SignIn
    }

/**
 * Maps a raw server error code from a metered endpoint to an [EntitlementRouteTarget],
 * returning `null` for unrelated error codes.
 */
fun routeForEntitlementError(
    errorCode: String?,
    isAuthenticated: Boolean,
): EntitlementRouteTarget? =
    when (errorCode) {
        UNAUTHENTICATED_ERROR_CODE -> EntitlementRouteTarget.SignIn
        ENTITLEMENT_REQUIRED_ERROR_CODE ->
            routeForEntitlementDenial(EntitlementDenial.SubscriptionRequired, isAuthenticated)
        else -> null
    }
