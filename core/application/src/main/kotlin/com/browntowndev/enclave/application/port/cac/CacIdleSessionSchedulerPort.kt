package com.browntowndev.enclave.application.port.cac

/**
 * Schedules the periodic idle-session check (ENC-389): Enclave is the only
 * backstop against a forgotten CAC session billing indefinitely, since the
 * daemon has no idle reaper. Implemented in :core:infrastructure:data over
 * WorkManager periodic work; scheduling is idempotent.
 */
interface CacIdleSessionSchedulerPort {
    fun schedulePeriodicCheck()
}
