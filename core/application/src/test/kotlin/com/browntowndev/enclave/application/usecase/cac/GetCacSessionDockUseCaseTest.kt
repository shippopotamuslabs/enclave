package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.CacWorkingDiffFixtures
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.core.testing.FakeCacWorkingDiffPort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeGitHubPrPort
import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStateResult
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacTodoItem
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestRef
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GetCacSessionDockUseCaseTest {
    private val bindingStore = FakeCacChatBindingStorePort()
    private val sessionPort = FakeCacSessionPort()
    private val pullRequestPort = FakeGitHubPrPort()
    private val workingDiffPort = FakeCacWorkingDiffPort()
    private val useCase =
        GetCacSessionDockUseCase(
            GetCacSessionStateUseCase(bindingStore, FetchCacSessionStateUseCase(sessionPort)),
            FetchChatSessionPullRequestsUseCase(
                bindingStore,
                FetchSessionLinkedPullRequestsUseCase(pullRequestPort),
            ),
            FetchChatWorkingDiffUseCase(
                bindingStore,
                FetchCacWorkingDiffUseCase(workingDiffPort),
                FakeEntitlementPort(EntitlementState.Entitled()),
            ),
        )

    private val state =
        CacSessionState(
            sessionId = SESSION_ID,
            status = CacSessionStatus.RUNNING,
            todos = listOf(CacTodoItem(text = "one", status = CacTodoItem.STATUS_DONE)),
        )
    private val diff = CacWorkingDiffFixtures.dirtyDiff.copy(sessionId = SESSION_ID)

    private fun seedBoundChat() {
        bindingStore.seed(
            CacChatBinding(
                chatId = CHAT_ID,
                sessionId = SESSION_ID,
                daemonUrl = "https://daemon.example.com/mcp",
                environment = "stratum",
                project = "cac-live-test",
                status = CacSessionStatus.RUNNING,
            ),
        )
        sessionPort.seedState(state)
        workingDiffPort.seed(diff)
    }

    private fun pullRequest(
        number: Int,
        headBranch: String,
        prState: GitHubPullRequestState = GitHubPullRequestState.OPEN,
    ): GitHubPullRequest =
        GitHubPrFixtures.mergeReadyPullRequest.copy(
            ref = GitHubPullRequestRef(GitHubPrFixtures.REPO_SLUG, number),
            headBranch = headBranch,
            state = prState,
        )

    @Test
    fun `one call returns all three typed successes and the preferred branch`() =
        runTest {
            seedBoundChat()
            val openPr = pullRequest(number = 7, headBranch = "feature/open")
            pullRequestPort.seed(SESSION_ID, openPr)

            val outcome = useCase(CHAT_ID)

            assertEquals(CacSessionStateResult.Success(state), outcome.state)
            assertEquals(GitHubPrResult.Success(listOf(openPr)), outcome.pullRequests)
            assertEquals(CacWorkingDiffResult.Success(diff), outcome.diff)
            assertEquals("feature/open", outcome.preferredBranch)
        }

    @Test
    fun `preferred branch is the first open pull request ahead of earlier closed ones`() =
        runTest {
            seedBoundChat()
            pullRequestPort.seed(
                SESSION_ID,
                pullRequest(number = 1, headBranch = "feature/closed", GitHubPullRequestState.CLOSED),
            )
            pullRequestPort.seed(SESSION_ID, pullRequest(number = 2, headBranch = "feature/open"))

            assertEquals("feature/open", useCase(CHAT_ID).preferredBranch)
        }

    @Test
    fun `preferred branch falls back to the first pull request when none is open`() =
        runTest {
            seedBoundChat()
            pullRequestPort.seed(
                SESSION_ID,
                pullRequest(number = 1, headBranch = "feature/first", GitHubPullRequestState.MERGED),
            )
            pullRequestPort.seed(
                SESSION_ID,
                pullRequest(number = 2, headBranch = "feature/second", GitHubPullRequestState.CLOSED),
            )

            assertEquals("feature/first", useCase(CHAT_ID).preferredBranch)
        }

    @Test
    fun `blank head branch and empty list yield no preferred branch`() =
        runTest {
            seedBoundChat()
            pullRequestPort.seed(SESSION_ID, pullRequest(number = 1, headBranch = "   "))
            assertNull(useCase(CHAT_ID).preferredBranch)

            pullRequestPort.unlinkAllPullRequests(SESSION_ID)
            val emptyOutcome = useCase(CHAT_ID)
            assertEquals(GitHubPrResult.Success(emptyList<GitHubPullRequest>()), emptyOutcome.pullRequests)
            assertNull(emptyOutcome.preferredBranch)
        }

    @Test
    fun `typed failures pass through per source without masking the others`() =
        runTest {
            seedBoundChat()
            val openPr = pullRequest(number = 7, headBranch = "feature/open")
            pullRequestPort.seed(SESSION_ID, openPr)

            sessionPort.getStateFailure = CacRemoteException.Unreachable()
            var outcome = useCase(CHAT_ID)
            assertEquals(
                CacSessionStateResult.Failure(CacConnectionDiagnostic.UNREACHABLE),
                outcome.state,
            )
            assertEquals(GitHubPrResult.Success(listOf(openPr)), outcome.pullRequests)
            assertEquals(CacWorkingDiffResult.Success(diff), outcome.diff)

            sessionPort.getStateFailure = null
            pullRequestPort.failure = GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED)
            outcome = useCase(CHAT_ID)
            assertEquals(CacSessionStateResult.Success(state), outcome.state)
            assertEquals(
                GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED),
                outcome.pullRequests,
            )
            assertNull(outcome.preferredBranch)
            assertEquals(CacWorkingDiffResult.Success(diff), outcome.diff)

            pullRequestPort.failure = null
            workingDiffPort.failure =
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            outcome = useCase(CHAT_ID)
            assertEquals(CacSessionStateResult.Success(state), outcome.state)
            assertEquals(GitHubPrResult.Success(listOf(openPr)), outcome.pullRequests)
            assertEquals(
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO),
                outcome.diff,
            )
        }

    @Test
    fun `cancellation propagates out of the combiner`() =
        runTest {
            seedBoundChat()
            pullRequestPort.linkedFetchGate = CompletableDeferred()

            var thrown: Throwable? = null
            val job = async { useCase(CHAT_ID) }
            runCurrent()
            job.cancel()
            try {
                job.await()
            } catch (error: CancellationException) {
                thrown = error
            }

            assertTrue(thrown is CancellationException, "expected CancellationException to propagate")
        }

    private companion object {
        const val CHAT_ID = "chat-1"
        const val SESSION_ID = "session-1"
    }
}
