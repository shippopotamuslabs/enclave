package com.browntowndev.enclave.domain.model.settings

/**
 * Non-secret CAC remote-coding defaults persisted in settings.
 * The gateway endpoint is a build-time constant, not a stored URL.
 */
data class CacConfig(
    val defaultEnvironment: String = "",
    val defaultProject: String = "",
    /**
     * Idle threshold for auto-stopping forgotten bound sessions (ENC-389):
     * minutes of daemon-reported inactivity with no process running before
     * the session is stopped. Values <= 0 disable idle auto-stop.
     */
    val idleStopThresholdMinutes: Int = DEFAULT_IDLE_STOP_THRESHOLD_MINUTES,
) {
    companion object {
        const val DEFAULT_IDLE_STOP_THRESHOLD_MINUTES = 30
    }
}
