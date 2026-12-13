package com.browntowndev.enclave.domain.model.cac

/**
 * Typed soft failures for CAC coding tools (ENC-379/392).
 *
 * This is the single source for coding-tool failure codes and model-facing
 * messages: plain Kotlin data only, no wire format. Each infrastructure
 * boundary (inference gate, data composite stub, executors) serializes the
 * same domain values into its result JSON, so the shapes cannot drift.
 * [cacSoftFailureFor] is the single source mapping daemon failures onto
 * this vocabulary (ENC-395 error pass).
 */
enum class CacToolErrorCode(
    val code: String,
    val defaultMessage: String,
) {
    NO_ACTIVE_CODING_SESSION(
        "no_active_coding_session",
        "No active coding session for this chat. Call start_coding_session first.",
    ),
    CODING_SESSION_PROVISIONING(
        "coding_session_provisioning",
        "The coding session is still provisioning. Retry shortly.",
    ),
    CODING_SESSION_CONFIRMATION_DECLINED(
        "coding_session_confirmation_declined",
        "The user declined to start a coding session.",
    ),
    INVALID_PATH(
        "invalid_path",
        "Invalid path. Paths must be relative to the coding session workspace.",
    ),
    CODING_DAEMON_ERROR(
        "coding_daemon_error",
        "The coding daemon reported an error.",
    ),
    CAC_NOT_CONFIGURED(
        "cac_not_configured",
        "Remote coding (CAC) is not configured. Tell the user to add their CAC daemon URL " +
            "and MCP password in Settings > Remote Coding Tools.",
    ),
    INVALID_ARGUMENT(
        "invalid_argument",
        "Invalid tool argument.",
    ),
    CAC_UNAUTHORIZED(
        "cac_unauthorized",
        "The coding daemon rejected the MCP password. Tell the user to check the MCP password " +
            "in Settings > Remote Coding Tools.",
    ),
    CAC_UNREACHABLE(
        "cac_unreachable",
        "The coding daemon could not be reached. Tell the user the daemon may be offline, then retry.",
    ),
    CAC_INVALID_CONFIGURATION(
        "cac_invalid_configuration",
        "The coding daemon configuration is invalid. Tell the user to check the daemon URL " +
            "in Settings > Remote Coding Tools.",
    ),
}

/** A model-facing soft failure for a coding tool call: [code] plus [message]. */
data class CacToolSoftFailure(
    val code: CacToolErrorCode,
    val message: String = code.defaultMessage,
)

/**
 * Maps a port-boundary failure onto its model-facing soft failure (ENC-395
 * error pass). Exhaustive over the sealed [CacRemoteException] hierarchy so
 * new failure kinds cannot silently fall into a catch-all. Single source for
 * the coding executor and the inference gate.
 */
fun cacSoftFailureFor(error: CacRemoteException): CacToolSoftFailure =
    when (error) {
        is CacRemoteException.SessionGone ->
            CacToolSoftFailure(
                CacToolErrorCode.NO_ACTIVE_CODING_SESSION,
                "The coding session no longer exists. Call start_coding_session to create a new one.",
            )
        is CacRemoteException.DaemonError ->
            CacToolSoftFailure(CacToolErrorCode.CODING_DAEMON_ERROR, error.errorMessage)
        CacRemoteException.Unauthorized -> CacToolSoftFailure(CacToolErrorCode.CAC_UNAUTHORIZED)
        is CacRemoteException.Unreachable -> CacToolSoftFailure(CacToolErrorCode.CAC_UNREACHABLE)
        is CacRemoteException.TransportIo ->
            CacToolSoftFailure(
                CacToolErrorCode.CAC_UNREACHABLE,
                "The request to the coding daemon failed in transport. Retry shortly; if it keeps " +
                    "failing, tell the user to check the daemon in Settings > Remote Coding Tools.",
            )
        CacRemoteException.InvalidUrl -> CacToolSoftFailure(CacToolErrorCode.CAC_INVALID_CONFIGURATION)
        CacRemoteException.NotMcpEndpoint -> CacToolSoftFailure(CacToolErrorCode.CAC_INVALID_CONFIGURATION)
        CacRemoteException.NotConfigured -> CacToolSoftFailure(CacToolErrorCode.CAC_NOT_CONFIGURED)
    }
