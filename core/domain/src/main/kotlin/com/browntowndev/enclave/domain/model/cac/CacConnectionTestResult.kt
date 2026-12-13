package com.browntowndev.enclave.domain.model.cac

/**
 * Typed diagnostics for a CAC connection test (ENC-387). Plain codes only:
 * display copy is a presentation concern (ENC-383 maps these to strings),
 * and no wire format ever appears in domain.
 */
enum class CacConnectionDiagnostic {
    /** No daemon URL or MCP password is configured (draft or stored). */
    NOT_CONFIGURED,

    /** The configured URL fails validation before any request is sent. */
    INVALID_URL,

    /** The daemon rejected the MCP password (HTTP 401). */
    UNAUTHORIZED,

    /** The daemon host could not be reached (DNS, connect, timeout). */
    UNREACHABLE,

    /** The endpoint answered, but not as an MCP server (wrong host/path/protocol). */
    NOT_MCP_ENDPOINT,

    /** The request failed in transport after connecting. */
    TRANSPORT_IO,

    /** Handshake and auth succeeded, but env.list failed; see Success. */
    ENV_LIST_FAILED,
}

/**
 * Outcome of a CAC connection test (ENC-387). [Failure] carries the single
 * diagnostic that ended the test; [Success] carries the daemon environments
 * and, when env.list degraded after a proven handshake, an
 * [CacConnectionDiagnostic.ENV_LIST_FAILED] diagnostic with an empty list.
 * Neither variant ever carries the password or the daemon session id
 * (sessions are not involved in a connection test).
 */
sealed interface CacConnectionTestResult {
    val diagnostic: CacConnectionDiagnostic?

    data class Success(
        val environments: List<CacEnvironmentInfo>,
        override val diagnostic: CacConnectionDiagnostic? = null,
    ) : CacConnectionTestResult

    data class Failure(
        override val diagnostic: CacConnectionDiagnostic,
    ) : CacConnectionTestResult
}
