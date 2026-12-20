package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.GitHubPrPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubMergeBlockReason
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestMergeability
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestReviewSnapshot
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail

/** In-memory [GitHubPrPort] fake (ENC-1067 / ENC-1069): seeded fixtures, failure toggle, merge mutation. */
class FakeGitHubPrPort : GitHubPrPort {
    var failWith: CacConnectionDiagnostic? = null
    var notConnected: Boolean = false
    var noBoundRepository: Boolean = false
    var noHeadBranch: Boolean = false
    private val pullRequests = linkedMapOf<SessionPullRequestKey, GitHubPullRequest>()
    private val diffs = mutableMapOf<SessionPullRequestKey, List<GitHubFileDiff>>()
    private val reviews = mutableMapOf<SessionPullRequestKey, GitHubPullRequestReviewSnapshot>()
    private val sessionLinks = mutableMapOf<String, List<Int>>()

    init {
        seedDefaults()
    }

    fun seedDefaults() {
        pullRequests.clear()
        diffs.clear()
        reviews.clear()
        sessionLinks.clear()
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
        val key = SessionPullRequestKey(sessionId, pullRequest.ref.number)
        pullRequests[key] = pullRequest
        diffs[key] = fileDiffs
        reviews[key] = review
        val linked = sessionLinks[sessionId].orEmpty()
        if (pullRequest.ref.number !in linked) {
            sessionLinks[sessionId] = linked + pullRequest.ref.number
        }
    }

    override suspend fun fetchSessionLinkedPullRequests(sessionId: String): GitHubPrResult<List<GitHubPullRequest>> {
        unavailable()?.let { return it }
        val numbers = sessionLinks[sessionId] ?: return GitHubPrResult.NotFound
        return GitHubPrResult.Success(numbers.mapNotNull { pullRequests[SessionPullRequestKey(sessionId, it)] })
    }

    override suspend fun fetchPullRequest(
        sessionId: String,
        number: Int,
    ): GitHubPrResult<GitHubPullRequest> {
        unavailable()?.let { return it }
        val pr = pullRequests[SessionPullRequestKey(sessionId, number)] ?: return GitHubPrResult.NotFound
        return GitHubPrResult.Success(pr)
    }

    override suspend fun fetchFileDiffs(
        sessionId: String,
        number: Int,
    ): GitHubPrResult<List<GitHubFileDiff>> {
        unavailable()?.let { return it }
        val key = SessionPullRequestKey(sessionId, number)
        if (key !in pullRequests) return GitHubPrResult.NotFound
        return GitHubPrResult.Success(diffs[key].orEmpty())
    }

    override suspend fun fetchChecksAndReviewState(
        sessionId: String,
        number: Int,
    ): GitHubPrResult<GitHubPullRequestReviewSnapshot> {
        unavailable()?.let { return it }
        val review = reviews[SessionPullRequestKey(sessionId, number)] ?: return GitHubPrResult.NotFound
        return GitHubPrResult.Success(review)
    }

    override suspend fun fetchSessionPullRequestDetail(
        sessionId: String,
        number: Int,
    ): GitHubPrResult<GitHubSessionPullRequestDetail> {
        unavailable()?.let { return it }
        val key = SessionPullRequestKey(sessionId, number)
        val pr = pullRequests[key] ?: return GitHubPrResult.NotFound
        val review = reviews[key] ?: return GitHubPrResult.NotFound
        return GitHubPrResult.Success(
            GitHubSessionPullRequestDetail(
                pullRequest = pr,
                diffs = diffs[key].orEmpty(),
                checksAndReview = review,
            ),
        )
    }

    override suspend fun mergePullRequest(
        sessionId: String,
        number: Int,
    ): GitHubPrResult<GitHubPullRequest> {
        unavailable()?.let { return it }
        val key = SessionPullRequestKey(sessionId, number)
        val current = pullRequests[key] ?: return GitHubPrResult.NotFound
        if (!current.canMerge()) {
            return GitHubPrResult.MergeBlocked(current.mergeBlockReason())
        }
        val merged =
            current.copy(
                state = GitHubPullRequestState.MERGED,
                mergeability = GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.ALREADY_MERGED),
            )
        pullRequests[key] = merged
        return GitHubPrResult.Success(merged)
    }

    private fun unavailable(): GitHubPrResult<Nothing>? =
        when {
            notConnected -> GitHubPrResult.NotConnected
            noBoundRepository -> GitHubPrResult.NoBoundRepository
            noHeadBranch -> GitHubPrResult.NoHeadBranch
            failWith != null -> GitHubPrResult.Failure(requireNotNull(failWith))
            else -> null
        }

    private data class SessionPullRequestKey(
        val sessionId: String,
        val number: Int,
    )
}
