package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.GitHubPrPort
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestRef
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestReviewSnapshot
import com.browntowndev.enclave.domain.model.cac.isValidGitHubHeadBranch
import com.browntowndev.enclave.domain.model.cac.isValidGitHubRepoSlug
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic
import kotlinx.coroutines.CancellationException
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
            return runGitHubPr { port.fetchSessionLinkedPullRequests(normalized) }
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
            if (!isValidGitHubRepoSlug(slug) || !isValidGitHubHeadBranch(branch)) {
                return GitHubPrResult.InvalidInput
            }
            return runGitHubPr { port.listPullRequests(slug, branch) }
        }
    }

class FetchGitHubPullRequestUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(ref: GitHubPullRequestRef): GitHubPrResult<GitHubPullRequest> {
            val normalized = ref.normalizedOrNull() ?: return GitHubPrResult.InvalidInput
            return runGitHubPr { port.fetchPullRequest(normalized) }
        }
    }

class FetchGitHubPullRequestFileDiffsUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(ref: GitHubPullRequestRef): GitHubPrResult<List<GitHubFileDiff>> {
            val normalized = ref.normalizedOrNull() ?: return GitHubPrResult.InvalidInput
            return runGitHubPr { port.fetchFileDiffs(normalized) }
        }
    }

class FetchGitHubPullRequestChecksAndReviewUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(ref: GitHubPullRequestRef): GitHubPrResult<GitHubPullRequestReviewSnapshot> {
            val normalized = ref.normalizedOrNull() ?: return GitHubPrResult.InvalidInput
            return runGitHubPr { port.fetchChecksAndReviewState(normalized) }
        }
    }

/** Merge via the port, which returns [GitHubPrResult.MergeBlocked] when GitHub rules refuse. */
class MergeGitHubPullRequestUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(ref: GitHubPullRequestRef): GitHubPrResult<GitHubPullRequest> {
            val normalized = ref.normalizedOrNull() ?: return GitHubPrResult.InvalidInput
            return runGitHubPr { port.mergePullRequest(normalized) }
        }
    }

private suspend fun <T> runGitHubPr(block: suspend () -> GitHubPrResult<T>): GitHubPrResult<T> =
    try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: CacRemoteException) {
        GitHubPrResult.Failure(error.toConnectionDiagnostic())
    }
