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
        "Remote coding is unavailable. Tell the user to sign in to Enclave with an entitled account.",
    ),
    INVALID_ARGUMENT(
        "invalid_argument",
        "Invalid tool argument.",
    ),
    CAC_UNAUTHORIZED(
        "cac_unauthorized",
        "Remote coding rejected the app's session. Tell the user the app could not verify its " +
            "session with remote coding.",
    ),
    CAC_UNREACHABLE(
        "cac_unreachable",
        "The coding daemon could not be reached. Tell the user the daemon may be offline, then retry.",
    ),
    CAC_INVALID_CONFIGURATION(
        "cac_invalid_configuration",
        "Remote coding could not start. Tell the user to try again later.",
    ),
    CHECKPOINT_EXPIRED(
        "checkpoint_expired",
        "The requested session checkpoint has expired. Do not silently start a fresh session; " +
            "tell the user the expiry date and ask how to proceed.",
    ),
    CHECKPOINT_RESTORE_FAILED(
        "checkpoint_restore_failed",
        "The requested session checkpoint could not be restored. Do not silently start a fresh " +
            "session; report the error to the user.",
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
        is CacRemoteException.CheckpointExpired -> checkpointExpiredSoftFailure(error)
        is CacRemoteException.CheckpointRestoreFailed ->
            CacToolSoftFailure(
                CacToolErrorCode.CHECKPOINT_RESTORE_FAILED,
                error.detail?.takeIf { it.isNotBlank() }
                    ?: CacToolErrorCode.CHECKPOINT_RESTORE_FAILED.defaultMessage,
            )
        CacRemoteException.Unauthorized -> CacToolSoftFailure(CacToolErrorCode.CAC_UNAUTHORIZED)
        is CacRemoteException.Unreachable -> CacToolSoftFailure(CacToolErrorCode.CAC_UNREACHABLE)
        is CacRemoteException.TransportIo ->
            CacToolSoftFailure(
                CacToolErrorCode.CAC_UNREACHABLE,
                "The request to remote coding failed in transport. Retry shortly; if it keeps " +
                    "failing, tell the user to try again later.",
            )
        CacRemoteException.InvalidUrl -> CacToolSoftFailure(CacToolErrorCode.CAC_INVALID_CONFIGURATION)
        CacRemoteException.NotMcpEndpoint -> CacToolSoftFailure(CacToolErrorCode.CAC_INVALID_CONFIGURATION)
        CacRemoteException.NotConfigured -> CacToolSoftFailure(CacToolErrorCode.CAC_NOT_CONFIGURED)
    }

private fun checkpointExpiredSoftFailure(error: CacRemoteException.CheckpointExpired): CacToolSoftFailure {
    val base =
        error.detail?.takeIf { it.isNotBlank() }
            ?: CacToolErrorCode.CHECKPOINT_EXPIRED.defaultMessage
    val msg =
        if (!error.expiresAt.isNullOrBlank() && !base.contains(error.expiresAt)) {
            "$base (expired: ${error.expiresAt})"
        } else {
            base
        }
    return CacToolSoftFailure(CacToolErrorCode.CHECKPOINT_EXPIRED, msg)
}
