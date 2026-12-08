package com.browntowndev.enclave.core.data.sync

/**
 * Telemetry upload configuration. Upload is enabled when Firebase config is backed by the project.
 */
data class TelemetryUploadConfig(
    val enabled: Boolean = false,
) {
    val isConfigured: Boolean
        get() = enabled
}
