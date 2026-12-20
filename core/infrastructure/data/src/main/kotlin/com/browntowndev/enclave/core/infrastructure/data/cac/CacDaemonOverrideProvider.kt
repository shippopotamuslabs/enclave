package com.browntowndev.enclave.core.infrastructure.data.cac

/**
 * Supplies a debug daemon override, or null when the build has none.
 * Release builds bind a provider that always returns null, so the
 * release client talks only to the ENC-1030 gateway. The override
 * never appears in Settings.
 *
 * A fun interface so unit tests can substitute a fixed override.
 */
fun interface CacDaemonOverrideProvider {
    fun override(): CacEndpoint?
}
