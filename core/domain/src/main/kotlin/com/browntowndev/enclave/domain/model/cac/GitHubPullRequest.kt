package com.browntowndev.enclave.domain.model.cac

/** GitHub pull-request values for the in-app PR viewer (ENC-1067). */
data class GitHubPullRequestRef(
    val repoSlug: String,
    val number: Int,
)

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

enum class GitHubMergeButtonState { ENABLED, DISABLED, BLOCKED }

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
) {
    fun mergeButtonState(): GitHubMergeButtonState =
        when (state) {
            GitHubPullRequestState.CLOSED, GitHubPullRequestState.MERGED -> GitHubMergeButtonState.DISABLED
            GitHubPullRequestState.OPEN ->
                when (mergeability) {
                    GitHubPullRequestMergeability.Mergeable -> GitHubMergeButtonState.ENABLED
                    is GitHubPullRequestMergeability.Blocked -> GitHubMergeButtonState.BLOCKED
                    GitHubPullRequestMergeability.Unknown -> GitHubMergeButtonState.DISABLED
                }
        }
}

enum class GitHubPullRequestFileStatus { ADDED, REMOVED, MODIFIED, RENAMED, COPIED, CHANGED, UNCHANGED }

data class GitHubPullRequestFile(
    val path: String,
    val status: GitHubPullRequestFileStatus,
    val additions: Int,
    val deletions: Int,
    val previousPath: String? = null,
)

enum class GitHubDiffLineKind { CONTEXT, ADDED, REMOVED }

data class GitHubDiffLine(
    val kind: GitHubDiffLineKind,
    val text: String,
    val oldLineNumber: Int? = null,
    val newLineNumber: Int? = null,
)

data class GitHubDiffHunk(
    val header: String,
    val lines: List<GitHubDiffLine>,
)

data class GitHubFileDiff(
    val path: String,
    val hunks: List<GitHubDiffHunk>,
    val truncated: Boolean,
)

enum class GitHubChecksOverall { NONE, PENDING, PASSING, FAILING }

enum class GitHubCheckStatus { QUEUED, IN_PROGRESS, COMPLETED }

enum class GitHubCheckConclusion {
    SUCCESS,
    FAILURE,
    NEUTRAL,
    CANCELLED,
    SKIPPED,
    TIMED_OUT,
    ACTION_REQUIRED,
    STARTUP_FAILURE,
    STALE,
}

data class GitHubCheckRun(
    val name: String,
    val status: GitHubCheckStatus,
    val conclusion: GitHubCheckConclusion? = null,
)

data class GitHubChecksSummary(
    val overall: GitHubChecksOverall,
    val runs: List<GitHubCheckRun> = emptyList(),
)

enum class GitHubReviewDecision { NONE, APPROVED, CHANGES_REQUESTED, REVIEW_REQUIRED, COMMENTED }

data class GitHubReviewState(
    val decision: GitHubReviewDecision,
    val conversationCount: Int,
    val unresolvedConversationCount: Int,
)

data class GitHubPullRequestReviewSnapshot(
    val checks: GitHubChecksSummary,
    val review: GitHubReviewState,
)

enum class GitHubPrDiagnostic { NOT_CONNECTED, UNAUTHORIZED, UNREACHABLE, TRANSPORT_IO }

/** Typed outcome for GitHub PR operations (ENC-1067). Ports never throw. */
sealed interface GitHubPrResult<out T> {
    data class Success<out T>(
        val value: T,
    ) : GitHubPrResult<T>

    data object InvalidInput : GitHubPrResult<Nothing>

    data object NotFound : GitHubPrResult<Nothing>

    data class MergeBlocked(
        val reason: GitHubMergeBlockReason,
    ) : GitHubPrResult<Nothing>

    data class Failure(
        val diagnostic: GitHubPrDiagnostic,
    ) : GitHubPrResult<Nothing>
}

private val REPO_SLUG_REGEX =
    Regex("^[A-Za-z0-9](?:[A-Za-z0-9_.-]*[A-Za-z0-9])?/[A-Za-z0-9](?:[A-Za-z0-9_.-]*[A-Za-z0-9])?$")

fun isValidGitHubRepoSlug(repoSlug: String): Boolean = REPO_SLUG_REGEX.matches(repoSlug.trim())
