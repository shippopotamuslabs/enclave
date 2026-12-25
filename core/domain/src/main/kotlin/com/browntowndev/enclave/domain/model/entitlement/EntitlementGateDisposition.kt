package com.browntowndev.enclave.domain.model.entitlement

import com.browntowndev.enclave.domain.model.auth.AccountPresence

enum class EntitlementGateDisposition {
    Bypass,
    Loading,
    Paywall,
    Admit,
}

/** Entry gate for the cloud path: no account and unfinished onboarding bypass it. */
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
        EntitlementState.Unknown,
        EntitlementState.SignedOut,
        -> EntitlementGateDisposition.Loading
    }
}
