package com.browntowndev.enclave.domain.model.settings

/**
 * Non-secret CAC remote-coding configuration persisted in settings.
 * The MCP password is never part of this model; it lives behind
 * `CacCredentialPort` in `:core:application` (ENC-380).
 */
data class CacConfig(
    val daemonUrl: String = "",
    val defaultEnvironment: String = "",
    val defaultProject: String = "",
    /**
     * Idle threshold for auto-stopping forgotten bound sessions (ENC-389):
     * minutes of daemon-reported inactivity with no process running before
     * the session is stopped. Values <= 0 disable idle auto-stop.
     */
    val idleStopThresholdMinutes: Int = DEFAULT_IDLE_STOP_THRESHOLD_MINUTES,
) {
    val isConfigured: Boolean
        get() = daemonUrl.isNotBlank()

    companion object {
        const val DEFAULT_IDLE_STOP_THRESHOLD_MINUTES = 30
    }
}
