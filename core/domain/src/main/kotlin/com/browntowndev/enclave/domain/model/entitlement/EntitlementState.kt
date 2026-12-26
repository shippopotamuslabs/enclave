package com.browntowndev.enclave.domain.model.entitlement

/**
 * Subscription entitlement for cloud sync and metered Cloud features.
 *
 * Resolved from the `checkEntitlement` callable (or last-known cached verdict
 * when the check fails/times out). Network or function failures never surface
 * as [NotEntitled].
 */
sealed interface EntitlementState {
    data class Entitled(
        val expiryTimeMillis: Long? = null,
    ) : EntitlementState

    data object NotEntitled : EntitlementState

    /** Reachable only while `checkEntitlement` is in flight with its timeout armed. */
    data object Checking : EntitlementState

    /** No cached verdict exists and the `checkEntitlement` call failed or timed out. */
    data object Error : EntitlementState

    data object SignedOut : EntitlementState
}
