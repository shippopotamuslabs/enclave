package com.browntowndev.enclave.application.port.telemetry

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Synchronous read of the user's automatic error-tracking consent, plus
 * reactive flows for coordinators that track consent changes.
 */
interface AutomaticErrorTrackingGatePort {
    val isEnabledFlow: StateFlow<Boolean>

    /**
     * Emits persisted consent values only after the backing store has loaded,
     * skipping any pre-load default placeholder. Defaults to [isEnabledFlow]
     * for synchronous implementations and fakes.
     */
    val resolvedEnabledFlow: Flow<Boolean>
        get() = isEnabledFlow

    fun isAutomaticErrorTrackingEnabled(): Boolean
}
