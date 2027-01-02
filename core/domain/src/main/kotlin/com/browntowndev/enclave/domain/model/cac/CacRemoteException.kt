package com.browntowndev.enclave.domain.model.cac

/**
 * Typed failures surfaceable at the CAC session port boundary (ENC-385).
 *
 * Implementations in the infrastructure layer translate transport, HTTP,
 * JSON-RPC, and daemon `isError` failures onto these types so no OkHttp,
 * JSON, or java.io exception types cross the port. The originating throwable
 * is preserved as [cause] where one exists.
 */
sealed class CacRemoteException(
    message: String? = null,
    cause: Throwable? = null,
) : Exception(message, cause) {
    /** No daemon URL/password is configured in settings. */
    data object NotConfigured : CacRemoteException("No CAC daemon is configured")

    /** The configured daemon URL fails validation before any request is sent. */
    data object InvalidUrl : CacRemoteException("The CAC daemon URL is invalid")

    /** The daemon host could not be reached (DNS, connect refused, TLS, timeout). */
    class Unreachable(
        cause: Throwable? = null,
    ) : CacRemoteException("The CAC daemon is unreachable", cause)

    /** The daemon rejected the MCP password (HTTP 401). */
    data object Unauthorized : CacRemoteException("The CAC daemon rejected the MCP password")

    /** The endpoint answered, but not as an MCP server (wrong host or path). */
    data object NotMcpEndpoint : CacRemoteException("The CAC daemon URL does not point to an MCP endpoint")

    /** The referenced session no longer exists on the daemon. */
    class SessionGone(
        val sessionId: String,
    ) : CacRemoteException("CAC session $sessionId no longer exists")

    /** The request failed in transport after connecting (I/O error, oversized or malformed response). */
    class TransportIo(
        cause: Throwable? = null,
    ) : CacRemoteException("The CAC daemon request failed in transport", cause)

    /** The daemon returned an `isError` tool result; [errorMessage] is its text, passed through verbatim. */
    class DaemonError(
        val errorMessage: String,
    ) : CacRemoteException(errorMessage)

    /** An explicit `checkpoint_id` passed to `session.create` has expired (CAC-120 / ENC-1493). */
    class CheckpointExpired(
        val checkpointId: String? = null,
        val expiresAt: String? = null,
        val detail: String? = null,
    ) : CacRemoteException(
            detail ?: buildString {
                append("Session checkpoint expired")
                if (!expiresAt.isNullOrBlank()) append(" on $expiresAt")
            },
        )

    /** An explicit `checkpoint_id` passed to `session.create` failed to restore (CAC-120 / ENC-1493). */
    class CheckpointRestoreFailed(
        val checkpointId: String? = null,
        val detail: String? = null,
    ) : CacRemoteException(detail ?: "Session checkpoint restore failed")
}
