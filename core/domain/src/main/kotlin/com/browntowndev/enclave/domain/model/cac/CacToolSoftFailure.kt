package com.browntowndev.enclave.domain.model.cac

/**
 * Typed soft failures for CAC coding tools (ENC-379/392).
 *
 * This is the single source for coding-tool failure codes and model-facing
 * messages: plain Kotlin data only, no wire format. Each infrastructure
 * boundary (inference gate, data composite stub, executors) serializes the
 * same domain values into its result JSON, so the shapes cannot drift.
 * ENC-395's error-message pass extends this vocabulary.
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
}

/** A model-facing soft failure for a coding tool call: [code] plus [message]. */
data class CacToolSoftFailure(
    val code: CacToolErrorCode,
    val message: String = code.defaultMessage,
)
