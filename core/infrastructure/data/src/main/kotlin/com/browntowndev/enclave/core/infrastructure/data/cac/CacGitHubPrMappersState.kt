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

internal class SessionPullRequestIdentity(
    val repo: String,
    val number: Int,
    val title: String,
    val state: GitHubPullRequestState,
    val author: String,
)

internal class SessionPullRequestRefs(
    val baseRef: String,
    val headRef: String,
    val mergeability: GitHubPullRequestMergeability,
    val body: String = "",
    val files: List<GitHubPullRequestFile> = emptyList(),
)

internal fun toSessionPullRequest(
    identity: SessionPullRequestIdentity,
    refs: SessionPullRequestRefs,
    isDraft: Boolean = false,
    additions: Int = 0,
    deletions: Int = 0,
): GitHubPullRequest =
    GitHubPullRequest(
        ref = GitHubPullRequestRef(identity.repo, identity.number),
        title = identity.title,
        body = refs.body,
        state = identity.state,
        authorLogin = identity.author,
        baseBranch = refs.baseRef,
        headBranch = refs.headRef,
        mergeability = refs.mergeability,
        files = refs.files,
        isDraft = isDraft,
        additions = additions,
        deletions = deletions,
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
