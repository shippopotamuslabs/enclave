package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.GitHubPrPort
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestReviewSnapshot
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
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
        suspend operator fun invoke(
            sessionId: String,
            number: Int,
        ): GitHubPrResult<GitHubPullRequest> {
            val normalized = normalizeSessionPullRequest(sessionId, number) ?: return GitHubPrResult.InvalidInput
            return runGitHubPr { port.fetchPullRequest(normalized.sessionId, normalized.number) }
        }
    }

class FetchGitHubPullRequestFileDiffsUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(
            sessionId: String,
            number: Int,
        ): GitHubPrResult<List<GitHubFileDiff>> {
            val normalized = normalizeSessionPullRequest(sessionId, number) ?: return GitHubPrResult.InvalidInput
            return runGitHubPr { port.fetchFileDiffs(normalized.sessionId, normalized.number) }
        }
    }

class FetchGitHubPullRequestChecksAndReviewUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(
            sessionId: String,
            number: Int,
        ): GitHubPrResult<GitHubPullRequestReviewSnapshot> {
            val normalized = normalizeSessionPullRequest(sessionId, number) ?: return GitHubPrResult.InvalidInput
            return runGitHubPr { port.fetchChecksAndReviewState(normalized.sessionId, normalized.number) }
        }
    }

class FetchGitHubSessionPullRequestDetailUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(
            sessionId: String,
            number: Int,
        ): GitHubPrResult<GitHubSessionPullRequestDetail> {
            val normalized = normalizeSessionPullRequest(sessionId, number) ?: return GitHubPrResult.InvalidInput
            return runGitHubPr { port.fetchSessionPullRequestDetail(normalized.sessionId, normalized.number) }
        }
    }

/** Merge via the port, which returns [GitHubPrResult.MergeBlocked] when GitHub rules refuse. */
class MergeGitHubPullRequestUseCase
    @Inject
    constructor(
        private val port: GitHubPrPort,
    ) {
        suspend operator fun invoke(
            sessionId: String,
            number: Int,
        ): GitHubPrResult<GitHubPullRequest> {
            val normalized = normalizeSessionPullRequest(sessionId, number) ?: return GitHubPrResult.InvalidInput
            return runGitHubPr { port.mergePullRequest(normalized.sessionId, normalized.number) }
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
        suspend operator fun invoke(chatId: String): GitHubPrResult<List<GitHubPullRequest>> {
            val sessionId = bindingStore.boundSessionId(chatId) ?: return missingChatResult(chatId)
            return fetchSession(sessionId)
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
            val sessionId = bindingStore.boundSessionId(chatId) ?: return missingChatResult(chatId)
            return fetchDetail(sessionId, number)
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
            val sessionId = bindingStore.boundSessionId(chatId) ?: return missingChatResult(chatId)
            return merge(sessionId, number)
        }
    }

private data class SessionPullRequestKey(
    val sessionId: String,
    val number: Int,
)

private fun normalizeSessionPullRequest(
    sessionId: String,
    number: Int,
): SessionPullRequestKey? {
    val normalized = sessionId.trim()
    if (normalized.isEmpty() || number <= 0) {
        return null
    }
    return SessionPullRequestKey(normalized, number)
}

private suspend fun CacChatBindingStorePort.boundSessionId(chatId: String): String? {
    val normalized = chatId.trim()
    if (normalized.isEmpty()) {
        return null
    }
    return get(normalized)?.sessionId
}

private fun missingChatResult(chatId: String): GitHubPrResult<Nothing> =
    if (chatId.trim().isEmpty()) {
        GitHubPrResult.InvalidInput
    } else {
        GitHubPrResult.NotFound
    }

private suspend fun <T> runGitHubPr(block: suspend () -> GitHubPrResult<T>): GitHubPrResult<T> =
    runCac(block) { error -> GitHubPrResult.Failure(error.toConnectionDiagnostic()) }
