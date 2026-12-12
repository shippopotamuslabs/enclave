package com.browntowndev.enclave.domain.model.cac

/**
 * Outcome of one deferred-stop attempt for a tombstoned CAC binding
 * (ENC-388), as reported by the lifecycle service to the stop worker.
 */
enum class CacPendingStopOutcome {
    /** Binding cleared (stopped, already gone, or nothing pending). */
    Cleared,

    /** Daemon unreachable this attempt; retry with backoff. */
    Retry,

    /** Configured daemon no longer matches the binding; leave the tombstone in place without retrying. */
    Mismatch,
}
