package com.browntowndev.enclave.application.port.telemetry

/**
 * Router inbound for exceptional-failure recording (ENC-281). The single
 * implementation is the telemetry router in `:core:infrastructure:data`,
 * which owns every Crashlytics SDK call: consent gate, scrubbing,
 * correlation custom keys and recording happen inside it. Callers declare
 * the fact; the router decides the store. Plain types only, no SDK.
 */
interface ExceptionalFailurePort {
    fun recordExceptionalFailure(
        tag: String,
        message: String,
        throwable: Throwable,
    )

    fun setExceptionalTrackingEnabled(enabled: Boolean)
}
