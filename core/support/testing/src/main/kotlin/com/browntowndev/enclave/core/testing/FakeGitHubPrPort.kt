package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.GitHubPrPort
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubMergeBlockReason
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestMergeability
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestReviewSnapshot
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestRef
import kotlinx.coroutines.CompletableDeferred

/** In-memory [GitHubPrPort] fake (ENC-1067 / ENC-1069): seeded fixtures, failure toggle, merge mutation. */
class FakeGitHubPrPort : GitHubPrPort {
    var failure: GitHubPrResult.Failure? = null
    var notConnected: Boolean = false
    var noBoundRepository: Boolean = false
    var noHeadBranch: Boolean = false
    var throwUnexpected: Boolean = false
    var linkedFetchCount: Int = 0
        private set
    var mergeCallCount: Int = 0
        private set
    var linkedFetchGate: CompletableDeferred<Unit>? = null
    var throwOnDetail: Boolean = false
    /** Detail-only gate (ENC-1428 correction): holds detail fetches so tests can interleave a merge reload. */
    var detailFetchGate: CompletableDeferred<Unit>? = null
    /** List-only failure (ENC-1428): detail fetches stay healthy while the linked list fails. */
    var linkedFetchFailure: GitHubPrResult.Failure? = null
    private val pullRequests = linkedMapOf<GitHubSessionPullRequestRef, GitHubPullRequest>()
    private val diffs = mutableMapOf<GitHubSessionPullRequestRef, List<GitHubFileDiff>>()
    private val reviews = mutableMapOf<GitHubSessionPullRequestRef, GitHubPullRequestReviewSnapshot>()
    private val sessionLinks = mutableMapOf<String, List<Int>>()

    init {
        seedDefaults()
    }

    fun seedDefaults() {
        pullRequests.clear()
        diffs.clear()
        reviews.clear()
        sessionLinks.clear()
        failure = null
        notConnected = false
        noBoundRepository = false
        noHeadBranch = false
        throwUnexpected = false
        linkedFetchCount = 0
        mergeCallCount = 0
        throwOnDetail = false
        detailFetchGate = null
        linkedFetchFailure = null
        seed(
            GitHubPrFixtures.SESSION_ID,
            GitHubPrFixtures.mergeReadyPullRequest,
            GitHubPrFixtures.mergeReadyDiffs,
            GitHubPrFixtures.passingChecksAndReview,
        )
        seed(
            GitHubPrFixtures.SESSION_ID,
            GitHubPrFixtures.mergeBlockedPullRequest,
            GitHubPrFixtures.mergeReadyDiffs,
            GitHubPrFixtures.failingChecksAndReview,
        )
        sessionLinks[GitHubPrFixtures.SESSION_ID] = listOf(GitHubPrFixtures.mergeReadyRef.number)
        sessionLinks[GitHubPrFixtures.EMPTY_SESSION_ID] = emptyList()
    }

    fun seed(
        sessionId: String,
        pullRequest: GitHubPullRequest,
        fileDiffs: List<GitHubFileDiff> = emptyList(),
        review: GitHubPullRequestReviewSnapshot = GitHubPrFixtures.passingChecksAndReview,
    ) {
        val key = GitHubSessionPullRequestRef(sessionId, pullRequest.ref.number)
        pullRequests[key] = pullRequest
        diffs[key] = fileDiffs
        reviews[key] = review
        val linked = sessionLinks[sessionId].orEmpty()
        if (pullRequest.ref.number !in linked) {
            sessionLinks[sessionId] = linked + pullRequest.ref.number
        }
    }

    /** Drops every session link so the next linked fetch succeeds with an empty list. */
    fun unlinkAllPullRequests(sessionId: String) {
        sessionLinks[sessionId] = emptyList()
    }

    override suspend fun fetchSessionLinkedPullRequests(sessionId: String): GitHubPrResult<List<GitHubPullRequest>> {
        linkedFetchCount++
        linkedFetchGate?.await()
        linkedFetchFailure?.let { return it }
        unavailable()?.let { return it }
        val numbers = sessionLinks[sessionId] ?: return GitHubPrResult.NotFound
        return GitHubPrResult.Success(
            numbers.mapNotNull { pullRequests[GitHubSessionPullRequestRef(sessionId, it)] },
        )
    }

    override suspend fun fetchPullRequest(ref: GitHubSessionPullRequestRef): GitHubPrResult<GitHubPullRequest> {
        unavailable()?.let { return it }
        val pr = pullRequests[ref] ?: return GitHubPrResult.NotFound
        return GitHubPrResult.Success(pr)
    }

    override suspend fun fetchFileDiffs(ref: GitHubSessionPullRequestRef): GitHubPrResult<List<GitHubFileDiff>> {
        unavailable()?.let { return it }
        if (ref !in pullRequests) return GitHubPrResult.NotFound
        return GitHubPrResult.Success(diffs[ref].orEmpty())
    }

    override suspend fun fetchChecksAndReviewState(
        ref: GitHubSessionPullRequestRef,
    ): GitHubPrResult<GitHubPullRequestReviewSnapshot> {
        unavailable()?.let { return it }
        val review = reviews[ref] ?: return GitHubPrResult.NotFound
        return GitHubPrResult.Success(review)
    }

    override suspend fun fetchSessionPullRequestDetail(
        ref: GitHubSessionPullRequestRef,
    ): GitHubPrResult<GitHubSessionPullRequestDetail> {
        detailFetchGate?.await()
        if (throwOnDetail) throw IllegalStateException("unexpected detail failure")
        unavailable()?.let { return it }
        val pr = pullRequests[ref] ?: return GitHubPrResult.NotFound
        val review = reviews[ref] ?: return GitHubPrResult.NotFound
        return GitHubPrResult.Success(
            GitHubSessionPullRequestDetail(
                pullRequest = pr,
                diffs = diffs[ref].orEmpty(),
                checksAndReview = review,
            ),
        )
    }

    override suspend fun mergePullRequest(ref: GitHubSessionPullRequestRef): GitHubPrResult<GitHubPullRequest> {
        mergeCallCount++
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

    private fun unavailable(): GitHubPrResult<Nothing>? {
        if (throwUnexpected) throw IllegalStateException("unexpected github pr failure")
        return when {
            notConnected -> GitHubPrResult.NotConnected
            noBoundRepository -> GitHubPrResult.NoBoundRepository
            noHeadBranch -> GitHubPrResult.NoHeadBranch
            failure != null -> requireNotNull(failure)
            else -> null
        }
    }
}
