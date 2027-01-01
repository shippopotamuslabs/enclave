package com.browntowndev.enclave.domain.model.cac

/** GitHub pull-request identity and merge eligibility for the in-app viewer (ENC-1067). */
data class GitHubPullRequestRef(
    val repoSlug: String,
    val number: Int,
) {
    /** Trimmed slug with valid `owner/repo` grammar and a positive number, or null. */
    fun normalizedOrNull(): GitHubPullRequestRef? {
        val slug = repoSlug.trim()
        if (!isValidGitHubRepoSlug(slug) || number <= 0) {
            return null
        }
        return copy(repoSlug = slug)
    }
}

/** Session-scoped pull-request identity used by the CAC-backed port (ENC-1069). */
data class GitHubSessionPullRequestRef(
    val sessionId: String,
    val number: Int,
) {
    /** Trimmed session id and a positive number, or null. */
    fun normalizedOrNull(): GitHubSessionPullRequestRef? {
        val normalized = sessionId.trim()
        if (normalized.isEmpty() || number <= 0) {
            return null
        }
        return copy(sessionId = normalized)
    }
}

enum class GitHubPullRequestState { OPEN, CLOSED, MERGED }

enum class GitHubMergeBlockReason {
    DRAFT,
    CONFLICTS,
    CHECKS_FAILING,
    REVIEW_REQUIRED,
    CHANGES_REQUESTED,
    BEHIND,
    UNSTABLE,
    CLOSED,
    ALREADY_MERGED,
    UNKNOWN,
}

/** GitHub-reported mergeability. [Unknown] is not treated as mergeable. */
sealed interface GitHubPullRequestMergeability {
    data object Mergeable : GitHubPullRequestMergeability

    data class Blocked(
        val reason: GitHubMergeBlockReason,
    ) : GitHubPullRequestMergeability

    data object Unknown : GitHubPullRequestMergeability
}

data class GitHubPullRequest(
    val ref: GitHubPullRequestRef,
    val title: String,
    val body: String,
    val state: GitHubPullRequestState,
    val authorLogin: String,
    val baseBranch: String,
    val headBranch: String,
    val mergeability: GitHubPullRequestMergeability,
    val files: List<GitHubPullRequestFile> = emptyList(),
    /** True for an open draft PR (ENC-1428); drafts fold into [GitHubMergeBlockReason.DRAFT] too. */
    val isDraft: Boolean = false,
    /** Total added lines reported for the PR head (ENC-1428); 0 when the source omits counts. */
    val additions: Int = 0,
    /** Total removed lines reported for the PR head (ENC-1428); 0 when the source omits counts. */
    val deletions: Int = 0,
) {
    /** True only when the PR is open and GitHub reports it mergeable. */
    fun canMerge(): Boolean =
        state == GitHubPullRequestState.OPEN && mergeability == GitHubPullRequestMergeability.Mergeable

    fun mergeBlockReason(): GitHubMergeBlockReason =
        when (val current = mergeability) {
            is GitHubPullRequestMergeability.Blocked -> current.reason
            GitHubPullRequestMergeability.Unknown -> GitHubMergeBlockReason.UNKNOWN
            GitHubPullRequestMergeability.Mergeable ->
                when (state) {
                    GitHubPullRequestState.MERGED -> GitHubMergeBlockReason.ALREADY_MERGED
                    GitHubPullRequestState.CLOSED -> GitHubMergeBlockReason.CLOSED
                    GitHubPullRequestState.OPEN -> GitHubMergeBlockReason.UNKNOWN
                }
        }
}
