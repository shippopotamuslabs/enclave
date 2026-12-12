package com.browntowndev.enclave.domain.model.cac

/**
 * One background process in a CAC session's folded state, mirroring the
 * daemon's process record. Timestamps are the daemon's ISO-8601 strings.
 */
data class CacProcessInfo(
    val processId: String,
    val command: String,
    val startedAt: String,
    val pid: Int? = null,
    val exitedAt: String? = null,
    val exitCode: Int? = null,
) {
    val isRunning: Boolean
        get() = exitedAt == null
}
