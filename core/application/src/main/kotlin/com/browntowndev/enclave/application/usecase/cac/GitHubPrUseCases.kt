package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.GitHubPrPort
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestReviewSnapshot
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestRef
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic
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

class FetchGitHubPullRequestUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(ref: GitHubSessionPullRequestRef): GitHubPrResult<GitHubPullRequest> {
            val normalized = ref.normalizedOrNull() ?: return GitHubPrResult.InvalidInput
            return runGitHubPr { port.fetchPullRequest(normalized) }
        }
    }

class FetchGitHubPullRequestFileDiffsUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(ref: GitHubSessionPullRequestRef): GitHubPrResult<List<GitHubFileDiff>> {
            val normalized = ref.normalizedOrNull() ?: return GitHubPrResult.InvalidInput
            return runGitHubPr { port.fetchFileDiffs(normalized) }
        }
    }

class FetchGitHubPullRequestChecksAndReviewUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(
            ref: GitHubSessionPullRequestRef,
        ): GitHubPrResult<GitHubPullRequestReviewSnapshot> {
            val normalized = ref.normalizedOrNull() ?: return GitHubPrResult.InvalidInput
            return runGitHubPr { port.fetchChecksAndReviewState(normalized) }
        }
    }

class FetchGitHubSessionPullRequestDetailUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(
            ref: GitHubSessionPullRequestRef,
        ): GitHubPrResult<GitHubSessionPullRequestDetail> {
            val normalized = ref.normalizedOrNull() ?: return GitHubPrResult.InvalidInput
            return runGitHubPr { port.fetchSessionPullRequestDetail(normalized) }
        }
    }

/** Merge via the port, which returns [GitHubPrResult.MergeBlocked] when GitHub rules refuse. */
class MergeGitHubPullRequestUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(ref: GitHubSessionPullRequestRef): GitHubPrResult<GitHubPullRequest> {
            val normalized = ref.normalizedOrNull() ?: return GitHubPrResult.InvalidInput
            return runGitHubPr { port.mergePullRequest(normalized) }
        }
    }

/**
 * Resolves the chat's CAC binding, then lists that session's pull requests.
 * The daemon session id stays out of presentation models.
 */
class FetchChatSessionPullRequestsUseCase
    @Inject
    constructor(
        private val bindingStore: CacChatBindingStorePort,
        private val fetchSession: FetchSessionLinkedPullRequestsUseCase,
    ) {
        suspend operator fun invoke(chatId: String): GitHubPrResult<List<GitHubPullRequest>> =
            when (val lookup = bindingStore.resolveChatSession(chatId)) {
                is ChatSessionResolution.Bound -> fetchSession(lookup.sessionId)
                ChatSessionResolution.InvalidInput -> GitHubPrResult.InvalidInput
                ChatSessionResolution.NotFound -> GitHubPrResult.NotFound
            }
    }

class FetchChatSessionPullRequestDetailUseCase
    @Inject
    constructor(
        private val bindingStore: CacChatBindingStorePort,
        private val fetchDetail: FetchGitHubSessionPullRequestDetailUseCase,
    ) {
        suspend operator fun invoke(
            chatId: String,
            number: Int,
        ): GitHubPrResult<GitHubSessionPullRequestDetail> {
            if (number <= 0) {
                return GitHubPrResult.InvalidInput
            }
            return when (val lookup = bindingStore.resolveChatSession(chatId)) {
                is ChatSessionResolution.Bound ->
                    fetchDetail(GitHubSessionPullRequestRef(lookup.sessionId, number))
                ChatSessionResolution.InvalidInput -> GitHubPrResult.InvalidInput
                ChatSessionResolution.NotFound -> GitHubPrResult.NotFound
            }
        }
    }

class MergeChatSessionPullRequestUseCase
    @Inject
    constructor(
        private val bindingStore: CacChatBindingStorePort,
        private val merge: MergeGitHubPullRequestUseCase,
    ) {
        suspend operator fun invoke(
            chatId: String,
            number: Int,
        ): GitHubPrResult<GitHubPullRequest> {
            if (number <= 0) {
                return GitHubPrResult.InvalidInput
            }
            return when (val lookup = bindingStore.resolveChatSession(chatId)) {
                is ChatSessionResolution.Bound ->
                    merge(GitHubSessionPullRequestRef(lookup.sessionId, number))
                ChatSessionResolution.InvalidInput -> GitHubPrResult.InvalidInput
                ChatSessionResolution.NotFound -> GitHubPrResult.NotFound
            }
        }
    }

private suspend fun <T> runGitHubPr(block: suspend () -> GitHubPrResult<T>): GitHubPrResult<T> =
    runCac(block) { error -> GitHubPrResult.Failure(error.toConnectionDiagnostic()) }
