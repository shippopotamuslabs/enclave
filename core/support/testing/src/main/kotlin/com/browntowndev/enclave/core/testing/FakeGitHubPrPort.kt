package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.GitHubPrPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubMergeBlockReason
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestMergeability
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestRef
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestReviewSnapshot
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState

/** In-memory [GitHubPrPort] fake (ENC-1067): seeded fixtures, failure toggle, merge mutation. */
class FakeGitHubPrPort : GitHubPrPort {
    var failWith: CacConnectionDiagnostic? = null
    var notConnected: Boolean = false
    private val pullRequests = linkedMapOf<GitHubPullRequestRef, GitHubPullRequest>()
    private val diffs = mutableMapOf<GitHubPullRequestRef, List<GitHubFileDiff>>()
    private val reviews = mutableMapOf<GitHubPullRequestRef, GitHubPullRequestReviewSnapshot>()
    private val sessionLinks = mutableMapOf<String, List<GitHubPullRequestRef>>()

    init {
        seedDefaults()
    }

    fun seedDefaults() {
        pullRequests.clear()
        diffs.clear()
        reviews.clear()
        sessionLinks.clear()
        seed(GitHubPrFixtures.mergeReadyPullRequest, GitHubPrFixtures.mergeReadyDiffs, GitHubPrFixtures.passingChecksAndReview)
        seed(GitHubPrFixtures.mergeBlockedPullRequest, GitHubPrFixtures.mergeReadyDiffs, GitHubPrFixtures.failingChecksAndReview)
        sessionLinks[GitHubPrFixtures.SESSION_ID] = listOf(GitHubPrFixtures.mergeReadyRef)
        sessionLinks[GitHubPrFixtures.EMPTY_SESSION_ID] = emptyList()
    }

    fun seed(
        pullRequest: GitHubPullRequest,
        fileDiffs: List<GitHubFileDiff> = emptyList(),
        review: GitHubPullRequestReviewSnapshot = GitHubPrFixtures.passingChecksAndReview,
    ) {
        pullRequests[pullRequest.ref] = pullRequest
        diffs[pullRequest.ref] = fileDiffs
        reviews[pullRequest.ref] = review
    }

    override suspend fun fetchSessionLinkedPullRequests(sessionId: String): GitHubPrResult<List<GitHubPullRequest>> {
        unavailable()?.let { return it }
        val refs = sessionLinks[sessionId] ?: return GitHubPrResult.NotFound
        return GitHubPrResult.Success(refs.mapNotNull { pullRequests[it] })
    }

    override suspend fun listPullRequests(
        repoSlug: String,
        headBranch: String,
    ): GitHubPrResult<List<GitHubPullRequest>> {
        unavailable()?.let { return it }
        val matches =
            pullRequests.values.filter { pr ->
                pr.ref.repoSlug == repoSlug && pr.headBranch == headBranch
            }
        return GitHubPrResult.Success(matches)
    }

    override suspend fun fetchPullRequest(ref: GitHubPullRequestRef): GitHubPrResult<GitHubPullRequest> {
        unavailable()?.let { return it }
        val pr = pullRequests[ref] ?: return GitHubPrResult.NotFound
        return GitHubPrResult.Success(pr)
    }

    override suspend fun fetchFileDiffs(ref: GitHubPullRequestRef): GitHubPrResult<List<GitHubFileDiff>> {
        unavailable()?.let { return it }
        if (ref !in pullRequests) {
            return GitHubPrResult.NotFound
        }
        return GitHubPrResult.Success(diffs[ref].orEmpty())
    }

    override suspend fun fetchChecksAndReviewState(
        ref: GitHubPullRequestRef,
    ): GitHubPrResult<GitHubPullRequestReviewSnapshot> {
        unavailable()?.let { return it }
        val review = reviews[ref] ?: return GitHubPrResult.NotFound
        return GitHubPrResult.Success(review)
    }

    override suspend fun mergePullRequest(ref: GitHubPullRequestRef): GitHubPrResult<GitHubPullRequest> {
        unavailable()?.let { return it }
        val current = pullRequests[ref] ?: return GitHubPrResult.NotFound
        if (!current.canMerge()) {
            return GitHubPrResult.MergeBlocked(current.mergeBlockReason())
        }
        val merged =
            current.copy(
                state = GitHubPullRequestState.MERGED,
                mergeability = GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.ALREADY_MERGED),
            )
        pullRequests[ref] = merged
        return GitHubPrResult.Success(merged)
    }

    private fun unavailable(): GitHubPrResult<Nothing>? =
        when {
            notConnected -> GitHubPrResult.NotConnected
            failWith != null -> GitHubPrResult.Failure(requireNotNull(failWith))
            else -> null
        }
}
