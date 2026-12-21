package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeGitHubPrPort
import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.GitHubMergeBlockReason
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestRef
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GitHubPrUseCasesTest {
    private val port = FakeGitHubPrPort()
    private val bindingStore = FakeCacChatBindingStorePort()
    private val fetchSession = FetchSessionLinkedPullRequestsUseCase(port)
    private val fetch = FetchGitHubPullRequestUseCase(port)
    private val diffs = FetchGitHubPullRequestFileDiffsUseCase(port)
    private val checks = FetchGitHubPullRequestChecksAndReviewUseCase(port)
    private val detail = FetchGitHubSessionPullRequestDetailUseCase(port)
    private val merge = MergeGitHubPullRequestUseCase(port)
    private val fetchChat = FetchChatSessionPullRequestsUseCase(bindingStore, fetchSession)
    private val fetchChatDetail = FetchChatSessionPullRequestDetailUseCase(bindingStore, detail)
    private val mergeChat = MergeChatSessionPullRequestUseCase(bindingStore, merge)
    private val mergeReadySessionRef =
        GitHubSessionPullRequestRef(GitHubPrFixtures.SESSION_ID, GitHubPrFixtures.mergeReadyRef.number)
    private val mergeBlockedSessionRef =
        GitHubSessionPullRequestRef(GitHubPrFixtures.SESSION_ID, GitHubPrFixtures.mergeBlockedRef.number)

    @Test
    fun `session list fetch diffs checks and detail succeed against fixtures`() =
        runTest {
            val session = fetchSession("  ${GitHubPrFixtures.SESSION_ID}  ")
            assertEquals(GitHubPrResult.Success(listOf(GitHubPrFixtures.mergeReadyPullRequest)), session)
            assertEquals(
                GitHubPrResult.Success(emptyList<GitHubPullRequest>()),
                fetchSession(GitHubPrFixtures.EMPTY_SESSION_ID),
            )

            assertEquals(
                GitHubPrResult.Success(GitHubPrFixtures.mergeReadyPullRequest),
                fetch(mergeReadySessionRef),
            )
            assertEquals(
                GitHubPrResult.Success(GitHubPrFixtures.mergeReadyDiffs),
                diffs(mergeReadySessionRef),
            )
            assertEquals(
                GitHubPrResult.Success(GitHubPrFixtures.passingChecksAndReview),
                checks(mergeReadySessionRef),
            )
            val loaded = detail(mergeReadySessionRef)
            assertTrue(loaded is GitHubPrResult.Success)
            assertEquals(GitHubPrFixtures.mergeReadyPullRequest, (loaded as GitHubPrResult.Success).value.pullRequest)
        }

    @Test
    fun `blank or malformed inputs return InvalidInput`() =
        runTest {
            assertEquals(GitHubPrResult.InvalidInput, fetchSession("  "))
            assertEquals(GitHubPrResult.InvalidInput, fetch(GitHubSessionPullRequestRef("  ", 42)))
            assertEquals(
                GitHubPrResult.InvalidInput,
                fetch(GitHubSessionPullRequestRef(GitHubPrFixtures.SESSION_ID, 0)),
            )
            assertEquals(
                GitHubPrResult.InvalidInput,
                diffs(GitHubSessionPullRequestRef(GitHubPrFixtures.SESSION_ID, -1)),
            )
            assertEquals(GitHubPrResult.InvalidInput, checks(GitHubSessionPullRequestRef(" ", 42)))
            assertEquals(
                GitHubPrResult.InvalidInput,
                detail(GitHubSessionPullRequestRef(GitHubPrFixtures.SESSION_ID, 0)),
            )
            assertEquals(
                GitHubPrResult.InvalidInput,
                merge(GitHubSessionPullRequestRef(GitHubPrFixtures.SESSION_ID, 0)),
            )
            assertEquals(GitHubPrResult.InvalidInput, fetchChat("  "))
            assertEquals(GitHubPrResult.InvalidInput, fetchChatDetail("", 42))
            assertEquals(GitHubPrResult.InvalidInput, mergeChat(" ", 42))
            assertEquals(GitHubPrResult.InvalidInput, fetchChatDetail("missing-chat", 0))
            assertEquals(GitHubPrResult.InvalidInput, mergeChat("missing-chat", -1))
        }

    @Test
    fun `unknown session pull request or unbound chat returns NotFound`() =
        runTest {
            assertEquals(GitHubPrResult.NotFound, fetchSession("missing-session"))
            val missing = GitHubSessionPullRequestRef(GitHubPrFixtures.SESSION_ID, 99)
            assertEquals(GitHubPrResult.NotFound, fetch(missing))
            assertEquals(GitHubPrResult.NotFound, diffs(missing))
            assertEquals(GitHubPrResult.NotFound, checks(missing))
            assertEquals(GitHubPrResult.NotFound, detail(missing))
            assertEquals(GitHubPrResult.NotFound, merge(missing))
            assertEquals(GitHubPrResult.NotFound, fetchChat("missing-chat"))
        }

    @Test
    fun `chat fetch and merge use the bound session id`() =
        runTest {
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            assertEquals(
                GitHubPrResult.Success(listOf(GitHubPrFixtures.mergeReadyPullRequest)),
                fetchChat(GitHubPrFixtures.CHAT_ID),
            )
            val loaded = fetchChatDetail(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            assertTrue(loaded is GitHubPrResult.Success)
            val merged = mergeChat(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            assertTrue(merged is GitHubPrResult.Success)
            assertEquals(GitHubPullRequestState.MERGED, (merged as GitHubPrResult.Success).value.state)
        }

    @Test
    fun `merge succeeds when GitHub reports mergeable and refuses blocked rules`() =
        runTest {
            val merged = merge(mergeReadySessionRef)
            assertTrue(merged is GitHubPrResult.Success)
            assertEquals(GitHubPullRequestState.MERGED, (merged as GitHubPrResult.Success).value.state)

            assertEquals(
                GitHubPrResult.MergeBlocked(GitHubMergeBlockReason.CHECKS_FAILING),
                merge(mergeBlockedSessionRef),
            )
            val stillOpen = fetch(mergeBlockedSessionRef) as GitHubPrResult.Success
            assertEquals(GitHubPullRequestState.OPEN, stillOpen.value.state)
        }

    @Test
    fun `port failures pass through every use case`() =
        runTest {
            port.failure = GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED)
            assertEquals(
                GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED),
                fetchSession(GitHubPrFixtures.SESSION_ID),
            )
            assertEquals(
                GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED),
                fetch(mergeReadySessionRef),
            )
            assertEquals(
                GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED),
                diffs(mergeReadySessionRef),
            )
            assertEquals(
                GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED),
                checks(mergeReadySessionRef),
            )
            assertEquals(
                GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED),
                detail(mergeReadySessionRef),
            )
            assertEquals(
                GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED),
                merge(mergeReadySessionRef),
            )
        }

    @Test
    fun `disconnected GitHub and missing session repo or branch stay typed`() =
        runTest {
            port.notConnected = true
            assertEquals(GitHubPrResult.NotConnected, fetchSession(GitHubPrFixtures.SESSION_ID))
            assertEquals(
                GitHubPrResult.NotConnected,
                merge(mergeReadySessionRef),
            )
            port.notConnected = false
            port.noBoundRepository = true
            assertEquals(GitHubPrResult.NoBoundRepository, fetchSession(GitHubPrFixtures.SESSION_ID))
            port.noBoundRepository = false
            port.noHeadBranch = true
            assertEquals(GitHubPrResult.NoHeadBranch, fetchSession(GitHubPrFixtures.SESSION_ID))
        }

    private fun seedBinding(
        chatId: String,
        sessionId: String,
    ) {
        bindingStore.seed(
            CacChatBinding(
                chatId = chatId,
                sessionId = sessionId,
                daemonUrl = "https://daemon.example.com/mcp",
                environment = "stratum",
                project = "enclave",
                status = CacSessionStatus.RUNNING,
            ),
        )
    }
}
