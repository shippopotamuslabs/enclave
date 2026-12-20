package com.browntowndev.enclave.application.port.cac

import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestRef
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestReviewSnapshot

/**
 * GitHub pull-request port (ENC-1067). Failures return typed [GitHubPrResult],
 * never throw, and never carry token material. Follows [GitHubConnectionPort].
 * Callers pass refs already normalized by [GitHubPullRequestRef.normalizedOrNull]
 * and a head branch accepted by [isValidGitHubHeadBranch].
 */
interface GitHubPrPort {
    /** PRs linked to a coding session; empty list is success when none exist. */
    suspend fun fetchSessionLinkedPullRequests(sessionId: String): GitHubPrResult<List<GitHubPullRequest>>

    suspend fun listPullRequests(
        repoSlug: String,
        headBranch: String,
    ): GitHubPrResult<List<GitHubPullRequest>>

    suspend fun fetchPullRequest(ref: GitHubPullRequestRef): GitHubPrResult<GitHubPullRequest>

    suspend fun fetchFileDiffs(ref: GitHubPullRequestRef): GitHubPrResult<List<GitHubFileDiff>>

    suspend fun fetchChecksAndReviewState(ref: GitHubPullRequestRef): GitHubPrResult<GitHubPullRequestReviewSnapshot>

    /** Merges only when GitHub reports the PR mergeable; otherwise [GitHubPrResult.MergeBlocked]. */
    suspend fun mergePullRequest(ref: GitHubPullRequestRef): GitHubPrResult<GitHubPullRequest>
}
