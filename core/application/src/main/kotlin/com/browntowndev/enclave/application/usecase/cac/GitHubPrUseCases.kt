package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.GitHubPrPort
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestRef
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestReviewSnapshot
import com.browntowndev.enclave.domain.model.cac.isValidGitHubRepoSlug
import javax.inject.Inject

/** Session-linked PR fetch (ENC-1067). Blank session id is [GitHubPrResult.InvalidInput]. */
class FetchSessionLinkedPullRequestsUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(sessionId: String): GitHubPrResult<List<GitHubPullRequest>> {
            val normalized = sessionId.trim()
            if (normalized.isEmpty()) {
                return GitHubPrResult.InvalidInput
            }
            return port.fetchSessionLinkedPullRequests(normalized)
        }
    }

class ListGitHubPullRequestsUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(
            repoSlug: String,
            headBranch: String,
        ): GitHubPrResult<List<GitHubPullRequest>> {
            val slug = repoSlug.trim()
            val branch = headBranch.trim()
            if (!isValidGitHubRepoSlug(slug) || branch.isEmpty()) {
                return GitHubPrResult.InvalidInput
            }
            return port.listPullRequests(slug, branch)
        }
    }

class FetchGitHubPullRequestUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(ref: GitHubPullRequestRef): GitHubPrResult<GitHubPullRequest> {
            val normalized = ref.normalizedOrNull() ?: return GitHubPrResult.InvalidInput
            return port.fetchPullRequest(normalized)
        }
    }

class FetchGitHubPullRequestFileDiffsUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(ref: GitHubPullRequestRef): GitHubPrResult<List<GitHubFileDiff>> {
            val normalized = ref.normalizedOrNull() ?: return GitHubPrResult.InvalidInput
            return port.fetchFileDiffs(normalized)
        }
    }

class FetchGitHubPullRequestChecksAndReviewUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(ref: GitHubPullRequestRef): GitHubPrResult<GitHubPullRequestReviewSnapshot> {
            val normalized = ref.normalizedOrNull() ?: return GitHubPrResult.InvalidInput
            return port.fetchChecksAndReviewState(normalized)
        }
    }

/**
 * Merge a PR only when [GitHubPullRequest.canMerge] is true.
 * Blocked, closed, and unknown states never call a forced merge.
 */
class MergeGitHubPullRequestUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(ref: GitHubPullRequestRef): GitHubPrResult<GitHubPullRequest> {
            val normalized = ref.normalizedOrNull() ?: return GitHubPrResult.InvalidInput
            return when (val current = port.fetchPullRequest(normalized)) {
                is GitHubPrResult.Success ->
                    if (current.value.canMerge()) {
                        port.mergePullRequest(normalized)
                    } else {
                        GitHubPrResult.MergeBlocked(current.value.mergeBlockReason())
                    }
                GitHubPrResult.InvalidInput -> GitHubPrResult.InvalidInput
                GitHubPrResult.NotFound -> GitHubPrResult.NotFound
                GitHubPrResult.NotConnected -> GitHubPrResult.NotConnected
                is GitHubPrResult.MergeBlocked -> current
                is GitHubPrResult.Failure -> current
            }
        }
    }

private fun GitHubPullRequestRef.normalizedOrNull(): GitHubPullRequestRef? {
    val slug = repoSlug.trim()
    if (!isValidGitHubRepoSlug(slug) || number <= 0) {
        return null
    }
    return copy(repoSlug = slug)
}
