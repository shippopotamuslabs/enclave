package com.browntowndev.enclave.application.port.cac

import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestReviewSnapshot
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestRef

/**
 * Session-scoped GitHub pull-request port (ENC-1067 / ENC-1069).
 * Failures return typed [GitHubPrResult], never throw, and never carry
 * token material. Callers pass refs already normalized by
 * [GitHubSessionPullRequestRef.normalizedOrNull].
 * Tenant identity comes from the verified Firebase session inside the adapter.
 */
interface GitHubPrPort {
    /** PRs linked to a coding session; empty list is success when none exist. */
    suspend fun fetchSessionLinkedPullRequests(sessionId: String): GitHubPrResult<List<GitHubPullRequest>>

    suspend fun fetchPullRequest(ref: GitHubSessionPullRequestRef): GitHubPrResult<GitHubPullRequest>

    suspend fun fetchFileDiffs(ref: GitHubSessionPullRequestRef): GitHubPrResult<List<GitHubFileDiff>>

    suspend fun fetchChecksAndReviewState(
        ref: GitHubSessionPullRequestRef,
    ): GitHubPrResult<GitHubPullRequestReviewSnapshot>

    /** Combined detail used by the viewer so one CAC GET fills every surface. */
    suspend fun fetchSessionPullRequestDetail(
        ref: GitHubSessionPullRequestRef,
    ): GitHubPrResult<GitHubSessionPullRequestDetail>

    /** Merges only when GitHub reports the PR mergeable; otherwise [GitHubPrResult.MergeBlocked]. */
    suspend fun mergePullRequest(ref: GitHubSessionPullRequestRef): GitHubPrResult<GitHubPullRequest>
}
