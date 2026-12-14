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
 * Wire keys for the correlation attributes (ENC-840). These strings are the
 * cross-store contract between the OTel log attributes and the Crashlytics
 * custom keys: records pivot between stores only while both sides spell the
 * keys identically, so both emitters reference these constants instead of
 * duplicating literals.
 */
object TelemetryCorrelationAttributes {
    const val SESSION_ID = "session.id"
    const val INSTALL_ID_HASH = "enclave.install.id_hash"
    const val APP_VERSION = "app.version"
}

/**
 * Supplies the current [TelemetryCorrelationContext]. Implementations live
 * in the app shell; telemetry emitters and the Crashlytics leg read the
 * context through this port so layering stays SDK-free in the core.
 */
interface TelemetryCorrelationProvider {
    fun correlationContext(): TelemetryCorrelationContext
}
