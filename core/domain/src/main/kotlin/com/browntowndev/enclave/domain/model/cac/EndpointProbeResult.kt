package com.browntowndev.enclave.domain.model.cac

/**
 * Outcome of a CAC endpoint reachability probe (ENC-1354). Distinguishes
 * a live probe result from a briefly cached one. [NO_ENDPOINT] means no
 * endpoint URL could be resolved at all.
 *
 * ENC-1356: a failed probe is not decisive on its own. [UNREACHABLE_LIVE]
 * is one unconfirmed live failure. [UNREACHABLE_CONFIRMED_LIVE] means the
 * probe exhausted its retries with consecutive failures and no recent
 * success inside the grace window, so CAC counts as down. Production
 * never emits [UNREACHABLE_CACHED] anymore: successes cache briefly,
 * failures never cache.
 */
enum class EndpointProbeResult {
    REACHABLE_LIVE,
    REACHABLE_CACHED,
    UNREACHABLE_LIVE,

    /**
     * Legacy decode-only value (ENC-1356): production never emits this
     * anymore; the entry stays so historical names still resolve.
     */
    UNREACHABLE_CACHED,
    UNREACHABLE_CONFIRMED_LIVE,
    NO_ENDPOINT,
    ;

    val isReachable: Boolean
        get() = this == REACHABLE_LIVE || this == REACHABLE_CACHED

    /** True only for the confirmed-down verdict: consecutive failures, no recent success (ENC-1356). */
    val isConfirmedDown: Boolean
        get() = this == UNREACHABLE_CONFIRMED_LIVE
}

