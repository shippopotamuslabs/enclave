package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.GitHubMergeBlockReason
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestFile
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestMergeability
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestRef
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState

internal fun mergeability(
    lifecycle: GitHubPullRequestState,
    draft: Boolean,
    mergeable: Boolean? = null,
    mergeBlockReason: String? = null,
): GitHubPullRequestMergeability {
    val reason = mergeBlockReason.toBlockReason()
    return when {
        reason != null -> GitHubPullRequestMergeability.Blocked(reason)
        lifecycle == GitHubPullRequestState.MERGED ->
            GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.ALREADY_MERGED)
        lifecycle == GitHubPullRequestState.CLOSED ->
            GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.CLOSED)
        draft -> GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.DRAFT)
        mergeable == true && lifecycle == GitHubPullRequestState.OPEN -> GitHubPullRequestMergeability.Mergeable
        else -> GitHubPullRequestMergeability.Unknown
    }
}

internal fun lifecycleState(
    state: String,
    merged: Boolean,
): GitHubPullRequestState =
    when {
        merged || state == "merged" -> GitHubPullRequestState.MERGED
        state == "closed" -> GitHubPullRequestState.CLOSED
        else -> GitHubPullRequestState.OPEN
    }

internal fun isDraft(
    state: String,
    draft: Boolean,
): Boolean = draft || state == "draft"

// ENC-943 (LongParameterList, 10 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal fun toSessionPullRequest(
    repo: String,
    number: Int,
    title: String,
    state: GitHubPullRequestState,
    author: String,
    baseRef: String,
    headRef: String,
    mergeability: GitHubPullRequestMergeability,
    body: String = "",
    files: List<GitHubPullRequestFile> = emptyList(),
): GitHubPullRequest =
    GitHubPullRequest(
        ref = GitHubPullRequestRef(repo, number),
        title = title,
        body = body,
        state = state,
        authorLogin = author,
        baseBranch = baseRef,
        headBranch = headRef,
        mergeability = mergeability,
        files = files,
    )

internal fun String?.toBlockReason(): GitHubMergeBlockReason? =
    when (this) {
        null -> null
        "draft" -> GitHubMergeBlockReason.DRAFT
        "conflicts" -> GitHubMergeBlockReason.CONFLICTS
        "checks_failing" -> GitHubMergeBlockReason.CHECKS_FAILING
        "review_required" -> GitHubMergeBlockReason.REVIEW_REQUIRED
        "changes_requested" -> GitHubMergeBlockReason.CHANGES_REQUESTED
        "behind" -> GitHubMergeBlockReason.BEHIND
        "unstable" -> GitHubMergeBlockReason.UNSTABLE
        "closed" -> GitHubMergeBlockReason.CLOSED
        "already_merged" -> GitHubMergeBlockReason.ALREADY_MERGED
        "unknown" -> GitHubMergeBlockReason.UNKNOWN
        else -> GitHubMergeBlockReason.UNKNOWN
    }
