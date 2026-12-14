package com.browntowndev.enclave.application.port.telemetry

/**
 * Shared correlation context stamped on telemetry log records (and mirrored
 * as Crashlytics custom keys) so records from both stores pivot into each
 * other (ENC-840). Values are plain strings: a per-launch [sessionId], a
 * salted hash of the install-scoped id ([installIdHash] — never the raw
 * install id), and the [appVersion].
 */
data class TelemetryCorrelationContext(
    val sessionId: String,
    val installIdHash: String,
    val appVersion: String,
)

/**
 * Supplies the current [TelemetryCorrelationContext]. Implementations live
 * in the app shell; telemetry emitters and the Crashlytics leg read the
 * context through this port so layering stays SDK-free in the core.
 */
interface TelemetryCorrelationProvider {
    fun correlationContext(): TelemetryCorrelationContext
}
