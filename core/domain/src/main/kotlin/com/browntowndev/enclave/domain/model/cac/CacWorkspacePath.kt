package com.browntowndev.enclave.domain.model.cac

/**
 * Workspace-relative path invariant for CAC coding tools (ENC-393).
 *
 * Paths naming session workspace files must be relative, non-blank, and
 * free of parent-directory segments. This is stricter than the daemon's
 * own resolution (which normalizes a/../b instead of rejecting it):
 * the host rejects before anything reaches the daemon, and the daemon
 * remains the backstop.
 *
 * Returns a human-readable rejection reason, or null when [path] is valid.
 */
fun cacWorkspacePathRejectionReason(path: String): String? =
    when {
        path.isBlank() -> "path must not be blank"
        path.isAbsoluteWorkspacePath() -> "absolute paths are not allowed"
        path.split('/', '\\').any { it == ".." } -> "paths must not contain '..' segments"
        else -> null
    }

private val ABSOLUTE_WINDOWS_PATH = Regex("^[A-Za-z]:[\\\\/]")

private fun String.isAbsoluteWorkspacePath(): Boolean = startsWith("/") || startsWith("\\") || ABSOLUTE_WINDOWS_PATH.containsMatchIn(this)
