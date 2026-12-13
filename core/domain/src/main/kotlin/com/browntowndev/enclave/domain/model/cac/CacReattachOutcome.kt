package com.browntowndev.enclave.domain.model.cac

/**
 * Result of reattaching a chat to its bound CAC session (ENC-388). The
 * lifecycle layer distinguishes these cases so callers never have to probe
 * the daemon to learn whether a binding is still usable:
 *
 * - Active: the bound session is readable and non-terminal on the daemon
 *   the binding was created against.
 * - Provisioning: the session exists but its environment setup is still
 *   replaying; callers should retry later rather than fail.
 * - Ended: the session is terminal (done/failed/stopped) or no longer
 *   exists on the daemon; present it as ended and offer a fresh session.
 * - DaemonMismatch: the configured daemon URL no longer matches the one
 *   the binding was created against; the binding must never be silently
 *   reattached against a different daemon.
 */
sealed interface CacReattachOutcome {
    data object NoBinding : CacReattachOutcome

    data class Active(
        val binding: CacChatBinding,
        val state: CacSessionState,
    ) : CacReattachOutcome

    data class Provisioning(
        val binding: CacChatBinding,
        val state: CacSessionState,
    ) : CacReattachOutcome

    data class Ended(
        val binding: CacChatBinding,
        val state: CacSessionState?,
    ) : CacReattachOutcome

    data class DaemonMismatch(
        val binding: CacChatBinding,
    ) : CacReattachOutcome
}
