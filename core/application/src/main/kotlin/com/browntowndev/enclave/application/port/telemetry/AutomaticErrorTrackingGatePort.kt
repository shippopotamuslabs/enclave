package com.browntowndev.enclave.application.port.telemetry

import kotlinx.coroutines.flow.StateFlow

/**
 * Synchronous read of the user's automatic error-tracking consent, plus a
 * reactive [isEnabledFlow] for coordinators that track consent changes.
 */
interface AutomaticErrorTrackingGatePort {
    val isEnabledFlow: StateFlow<Boolean>

    fun isAutomaticErrorTrackingEnabled(): Boolean
}
