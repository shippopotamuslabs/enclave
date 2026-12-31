package com.browntowndev.enclave.domain.model.cac

/**
 * Outcome of a CAC endpoint reachability probe (ENC-1354). Distinguishes
 * a live probe result from a briefly cached one so decision traces can
 * show which answer routed a turn. [NO_ENDPOINT] means no endpoint URL
 * could be resolved at all.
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
     * Legacy decode-only value for historical telemetry payloads (ENC-1356):
     * production never emits this anymore, but old payloads that carry the
     * name `UNREACHABLE_CACHED` must still decode. See
     * `TelemetryEventDecisionCodec.decodeDecisionTraceOutcome`, which reads
     * `probeResult` via `enumOrNull<EndpointProbeResult>`.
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

/**
 * Turn preparation failed because the probe confirmed CAC down
 * (ENC-1356). Copy says the coding environment could not be confirmed;
 * probe evidence alone never claims it is unreachable.
 */
class CacEnvironmentUnconfirmedException : Exception(
    "The coding environment could not be confirmed. Check your connection and try again.",
)
