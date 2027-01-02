package com.browntowndev.enclave.domain.model.cac

/**
 * Typed diagnostics for a CAC gateway or dashboard call (ENC-387).
 * Plain codes only: display copy is a presentation concern, and no
 * wire format ever appears in domain.
 */
enum class CacConnectionDiagnostic {
    /** The caller is not signed in, so the gateway cannot be reached. */
    NOT_CONFIGURED,

    /** The gateway URL fails validation before any request is sent. */
    INVALID_URL,

    /** The gateway rejected the Firebase ID token (HTTP 401). */
    UNAUTHORIZED,

    /** The gateway host could not be reached (DNS, connect, timeout). */
    UNREACHABLE,

    /** The endpoint answered, but not as the expected CAC API. */
    NOT_MCP_ENDPOINT,

    /** The request failed in transport after connecting. */
    TRANSPORT_IO,

    /** The call succeeded at the transport layer, but a follow-up list failed. */
    ENV_LIST_FAILED,
}

/**
 * Maps a transport/configuration failure onto the shared CAC diagnostic
 * vocabulary. Handshake-phase daemon/protocol errors read as a non-MCP
 * answer; SessionGone keeps its own diagnostic so the exhaustive branch
 * cannot slip silently.
 */
fun CacRemoteException.toConnectionDiagnostic(): CacConnectionDiagnostic =
    when (this) {
        CacRemoteException.NotConfigured -> CacConnectionDiagnostic.NOT_CONFIGURED
        CacRemoteException.InvalidUrl -> CacConnectionDiagnostic.INVALID_URL
        CacRemoteException.Unauthorized -> CacConnectionDiagnostic.UNAUTHORIZED
        is CacRemoteException.Unreachable -> CacConnectionDiagnostic.UNREACHABLE
        CacRemoteException.NotMcpEndpoint -> CacConnectionDiagnostic.NOT_MCP_ENDPOINT
        is CacRemoteException.TransportIo -> CacConnectionDiagnostic.TRANSPORT_IO
        is CacRemoteException.DaemonError,
        is CacRemoteException.CheckpointExpired,
        is CacRemoteException.CheckpointRestoreFailed,
        -> CacConnectionDiagnostic.NOT_MCP_ENDPOINT
        is CacRemoteException.SessionGone -> CacConnectionDiagnostic.ENV_LIST_FAILED
    }
