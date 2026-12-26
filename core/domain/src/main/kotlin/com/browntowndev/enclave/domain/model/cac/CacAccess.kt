package com.browntowndev.enclave.domain.model.cac

import com.browntowndev.enclave.domain.model.entitlement.EntitlementState

/**
 * CAC availability from auth + entitlement (ENC-1032).
 *
 * Signed-out and local-only users see no CAC surface. Signed-in users
 * without a subscription hit the same paywall as Settings. Entitled
 * users get the live gateway path. [EntitlementState.Checking] and
 * [EntitlementState.Error] stay hidden so a transient entitlement check never
 * flashes a paywall.
 */
enum class CacAccess {
    Hidden,
    Paywall,
    Live,
}

fun EntitlementState.toCacAccess(): CacAccess =
    when (this) {
        is EntitlementState.Entitled -> CacAccess.Live
        EntitlementState.NotEntitled -> CacAccess.Paywall
        EntitlementState.SignedOut,
        EntitlementState.Checking,
        EntitlementState.Error,
        -> CacAccess.Hidden
    }
