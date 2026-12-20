package com.browntowndev.enclave.domain.model.cac

/** File status reported by the CAC working-diff endpoint (ENC-1066 / ENC-1070). */
enum class CacWorkingDiffFileStatus { ADDED, DELETED, MODIFIED }

/**
 * One path in a session working tree versus the session baseline.
 * [hunks] are parsed from the daemon unified diff; [unifiedDiff] is the
 * original text so truncation and binary files stay inspectable.
 */
data class CacWorkingDiffFile(
    val path: String,
    val oldPath: String?,
    val status: CacWorkingDiffFileStatus,
    val additions: Int,
    val deletions: Int,
    val binary: Boolean,
    val unifiedDiff: String,
    val hunks: List<GitHubDiffHunk>,
    val truncated: Boolean,
)

/**
 * Unpushed working-tree diff for one CAC coding session (ENC-1070).
 * [clean] is true only when [files] is empty. A daemon error is never
 * represented as a clean tree.
 */
data class CacWorkingDiff(
    val sessionId: String,
    val baseRef: String,
    val baseSha: String,
    val headSha: String,
    val clean: Boolean,
    val truncated: Boolean,
    val fileMaxBytes: Int,
    val totalMaxBytes: Int,
    val files: List<CacWorkingDiffFile>,
) {
    init {
        require(sessionId.isNotBlank()) { "sessionId must be non-blank" }
        require(clean == files.isEmpty()) { "clean is true only when files is empty" }
        require(!clean || !truncated) { "a clean tree cannot be truncated" }
    }
}
