package com.browntowndev.enclave.application.port.telemetry

/**
 * Schedules or cancels the periodic telemetry upload work (ENC-786).
 * Implemented in :core:infrastructure:data over WorkManager; scheduling
 * is idempotent and gated there on consent/entitlement state.
 */
interface TelemetryUploadSchedulerPort {
    fun schedule()

    fun cancel()

    fun triggerImmediateUpload()
}
