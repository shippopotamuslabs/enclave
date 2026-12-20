package com.browntowndev.enclave.domain.model.cac

/**
 * Combined session pull-request detail for the in-app viewer (ENC-1069).
 * One CAC GET fills header, files, diffs, checks, and review.
 */
data class GitHubSessionPullRequestDetail(
    val pullRequest: GitHubPullRequest,
    val diffs: List<GitHubFileDiff>,
    val checksAndReview: GitHubPullRequestReviewSnapshot,
    val truncated: Boolean = false,
    val bodyTruncated: Boolean = false,
)
