package com.browntowndev.enclave.domain.model.cac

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
