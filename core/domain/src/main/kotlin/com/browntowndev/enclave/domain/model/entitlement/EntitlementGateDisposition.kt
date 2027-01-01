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
    SignIn,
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
    // ENC-1450: incomplete onboarding stays reachable inside the nav graph
    // for every presence/entitlement combination, including Checking. The
    // nav graph starts at onboarding in this state, so no app content or
    // turn path is reachable; the ENC-1342 turn hold still applies as soon
    // as onboarding completes (below) and at turn preparation itself.
    if (!onboardingCompleted) return EntitlementGateDisposition.Bypass
    // ENC-1450 supersedes the ENC-507/ENC-588 no-account bypass: app entry
    // requires SignedIn + Entitled, so NoAccount routes to sign-in whatever
    // the settled verdict says. Signing in settles presence and the gate
    // re-evaluates from there. Checking is exempt: the ENC-1342 hold below
    // keeps the startup screen while the first check is in flight, for
    // every presence.
    if (presence == AccountPresence.NoAccount && entitlement != EntitlementState.Checking) {
        return EntitlementGateDisposition.SignIn
    }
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
        // ENC-1450: SignedOut entitlement with SignedIn presence (revoked or
        // expired session, account switch) routes to sign-in instead of
        // holding on Loading indefinitely.
        EntitlementState.SignedOut -> EntitlementGateDisposition.SignIn
        // ENC-1342: the transient Checking hold. Reachable here because the
        // NoAccount guard above exempts Checking for every presence.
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
