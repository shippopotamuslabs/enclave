package com.browntowndev.enclave.core.infrastructure.data.cac

/**
 * Debug-only direct-daemon override (ENC-1032). Release builds bind a
 * provider that always returns null, so the release client talks only
 * to the ENC-1030 gateway. The override never appears in Settings.
 */
data class CacDaemonOverride(
    val mcpUrl: String,
    val bearerToken: String,
)

/**
 * Supplies a debug daemon override, or null when the build has none.
 * A fun interface so unit tests can substitute a fixed override.
 */
fun interface CacDaemonOverrideProvider {
    fun override(): CacDaemonOverride?
}
