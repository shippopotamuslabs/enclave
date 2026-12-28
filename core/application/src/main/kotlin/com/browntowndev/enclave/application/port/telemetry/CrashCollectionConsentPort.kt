package com.browntowndev.enclave.application.port.telemetry

/**
 * Controls Crashlytics collection consent at runtime (ENC-1286).
 *
 * Passing `enabled = false` stops future crash report collection AND deletes
 * any unsent locally queued crash reports so opted-out devices never upload
 * buffered reports later.
 */
interface CrashCollectionConsentPort {
    /**
     * Enables or disables crash collection. When `false`, implementations must
     * disable collection first and then delete unsent queued reports.
     */
    fun setCrashCollectionEnabled(enabled: Boolean)
}
