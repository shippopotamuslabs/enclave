package com.browntowndev.enclave.domain.model.cac

/**
 * Outcome of a CAC endpoint reachability probe (ENC-1354). Distinguishes
 * a live probe result from a briefly cached one so decision traces can
 * show which answer routed a turn. [NO_ENDPOINT] means no endpoint URL
 * could be resolved at all.
 */
enum class EndpointProbeResult {
    REACHABLE_LIVE,
    REACHABLE_CACHED,
    UNREACHABLE_LIVE,
    UNREACHABLE_CACHED,
    NO_ENDPOINT,
    ;

    val isReachable: Boolean
        get() = this == REACHABLE_LIVE || this == REACHABLE_CACHED
}
