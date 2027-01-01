package com.browntowndev.enclave.core.ui.cac

import androidx.compose.runtime.Immutable

enum class GitHubPrLifecycleUi { Open, Closed, Merged }

@Immutable
data class GitHubPrHeaderContentUi(
    val title: String,
    val body: String,
    val authorLogin: String,
    val state: GitHubPrLifecycleUi,
    val repoSlug: String,
    val number: Int,
    val baseBranch: String,
    val headBranch: String,
    /** 1-based position in the session PR list (ENC-1428); null when the list has one PR or position is unknown. */
    val position: GitHubPrPositionUi? = null,
)

/** Position of the shown PR inside its session list (ENC-1428): [index] is 1-based in returned list order. */
@Immutable
data class GitHubPrPositionUi(
    val index: Int,
    val total: Int,
)

enum class GitHubPrChecksOverallUi { None, Pending, Passing, Failing }

enum class GitHubPrCheckStatusUi { Queued, InProgress, Completed }

enum class GitHubPrCheckConclusionUi {
    Success,
    Failure,
    Neutral,
    Cancelled,
    Skipped,
    TimedOut,
    ActionRequired,
    StartupFailure,
    Stale,
}

@Immutable
data class GitHubPrCheckRunUi(
    val name: String,
    val status: GitHubPrCheckStatusUi,
    val conclusion: GitHubPrCheckConclusionUi? = null,
)

@Immutable
data class GitHubPrChecksContentUi(
    val overall: GitHubPrChecksOverallUi,
    val runs: List<GitHubPrCheckRunUi> = emptyList(),
)

enum class GitHubPrReviewDecisionUi { None, Approved, ChangesRequested, ReviewRequired, Commented }

@Immutable
data class GitHubPrReviewContentUi(
    val decision: GitHubPrReviewDecisionUi,
    val conversationCount: Int,
    val unresolvedConversationCount: Int,
)

enum class GitHubPrMergeBlockReasonUi {
    Draft,
    Conflicts,
    ChecksFailing,
    ReviewRequired,
    ChangesRequested,
    Behind,
    Unstable,
    Closed,
    AlreadyMerged,
    Unknown,
}

@Immutable
sealed interface GitHubPrMergeContentUi {
    data object Ready : GitHubPrMergeContentUi

    data class Blocked(
        val reason: GitHubPrMergeBlockReasonUi,
    ) : GitHubPrMergeContentUi
}

enum class GitHubPrFileStatusUi { Added, Removed, Modified, Renamed, Copied, Changed, Unchanged }

/**
 * One unified file row (ENC-1427): file-list facts (status, counts,
 * previous path) joined with the file's diff hunks. [fileName] is the
 * path segment after the last `/`; [directory] is the prefix before it,
 * or null for root-level files. Both derive in the mappers.
 */
@Immutable
data class GitHubPrFileDiffRowUi(
    val path: String,
    val fileName: String,
    val directory: String? = null,
    val previousPath: String? = null,
    val status: GitHubPrFileStatusUi,
    val additions: Int,
    val deletions: Int,
    val expanded: Boolean = false,
    val truncated: Boolean = false,
    val hunks: List<GitHubPrDiffHunkUi> = emptyList(),
)

enum class GitHubPrDiffLineKindUi { Context, Added, Removed }

@Immutable
data class GitHubPrDiffLineUi(
    val kind: GitHubPrDiffLineKindUi,
    val text: String,
    val oldLineNumber: Int? = null,
    val newLineNumber: Int? = null,
)

@Immutable
data class GitHubPrDiffHunkUi(
    val header: String,
    val lines: List<GitHubPrDiffLineUi>,
)

