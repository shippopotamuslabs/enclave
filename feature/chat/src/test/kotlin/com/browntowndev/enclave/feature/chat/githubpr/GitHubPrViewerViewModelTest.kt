package com.browntowndev.enclave.feature.chat.githubpr

import com.browntowndev.enclave.application.port.cac.GitHubPrPort
import com.browntowndev.enclave.application.usecase.cac.FetchChatSessionPullRequestDetailUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchChatSessionPullRequestsUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchGitHubSessionPullRequestDetailUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchSessionLinkedPullRequestsUseCase
import com.browntowndev.enclave.application.usecase.cac.MergeChatSessionPullRequestUseCase
import com.browntowndev.enclave.application.usecase.cac.MergeGitHubPullRequestUseCase
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeGitHubPrPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.cac.GitHubPrLifecycleUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrMergeContentUi
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestReviewSnapshot
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestRef
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class GitHubPrViewerViewModelTest {
    private lateinit var port: FakeGitHubPrPort
    private lateinit var bindingStore: FakeCacChatBindingStorePort
    private val errorHandler = FakeViewModelErrorHandler()
    private lateinit var viewModel: GitHubPrViewerViewModel

    @BeforeEach
    fun setup() {
        port = FakeGitHubPrPort()
        bindingStore = FakeCacChatBindingStorePort()
        errorHandler.handledRequests.clear()
        viewModel =
            GitHubPrViewerViewModel(
                FetchChatSessionPullRequestsUseCase(bindingStore, FetchSessionLinkedPullRequestsUseCase(port)),
                FetchChatSessionPullRequestDetailUseCase(bindingStore, FetchGitHubSessionPullRequestDetailUseCase(port)),
                MergeChatSessionPullRequestUseCase(bindingStore, MergeGitHubPullRequestUseCase(port)),
                errorHandler,
            )
    }

    @Test
    fun boundChat_loadsMergeReadyPullRequest() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            val ready = viewModel.uiState.value as GitHubPrViewerScreenState.Ready
            assertEquals(GitHubPrFixtures.mergeReadyPullRequest.title, ready.content.header.title)
            assertEquals(GitHubPrMergeContentUi.Ready, ready.content.merge)
        }

    @Test
    fun emptySession_loadsEmptyState() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.EMPTY_CHAT_ID, GitHubPrFixtures.EMPTY_SESSION_ID)
            viewModel.load(GitHubPrFixtures.EMPTY_CHAT_ID)
            advanceUntilIdle()
            assertEquals(
                GitHubPrViewerScreenState.Empty,
                viewModel.uiState.value,
            )
        }

    @Test
    fun mergeReady_mergesAndRefreshesMergedState() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            viewModel.onMerge()
            advanceUntilIdle()
            val ready = viewModel.uiState.value as GitHubPrViewerScreenState.Ready
            assertEquals(GitHubPrLifecycleUi.Merged, ready.content.header.state)
            assertTrue(ready.content.merge is GitHubPrMergeContentUi.Blocked)
        }

    @Test
    fun mergeReady_ignoresRepeatedMergeTaps() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            viewModel.onMerge()
            viewModel.onMerge()
            advanceUntilIdle()
            val ready = viewModel.uiState.value as GitHubPrViewerScreenState.Ready
            assertEquals(GitHubPrLifecycleUi.Merged, ready.content.header.state)
            assertTrue(ready.content.merge is GitHubPrMergeContentUi.Blocked)
        }

    @Test
    fun mergeRefresh_keepsCollapsedDiffsCollapsed() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            val path = GitHubPrFixtures.mergeReadyDiffs.first().path
            viewModel.onToggleExpanded(path)
            viewModel.onMerge()
            advanceUntilIdle()
            val ready = viewModel.uiState.value as GitHubPrViewerScreenState.Ready
            val collapsed = ready.content.diffs.first { it.path == path }
            assertFalse(collapsed.expanded)
        }

    @Test
    fun unexpectedFailure_isDaemonError() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            port.throwUnexpected = true
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            assertEquals(
                GitHubPrViewerScreenState.Failed(GitHubPrViewerFailureUi.DaemonError),
                viewModel.uiState.value,
            )
            val request = errorHandler.handledRequests.single()
            assertEquals("chat.githubpr.list.load", request.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, request.classification)
            assertEquals("GitHub PR list load failed unexpectedly", request.devMessage)
            assertTrue(request.cause is IllegalStateException)
        }

    @Test
    fun listFailure_reportsExceptionalWithDiagnosticAndErrorType_uiStateUnchanged() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            port.failWith = CacConnectionDiagnostic.TRANSPORT_IO
            port.failErrorType = OperationErrorType.HTTP_5XX
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            assertEquals(
                GitHubPrViewerScreenState.Failed(GitHubPrViewerFailureUi.DaemonError),
                viewModel.uiState.value,
            )
            val request = errorHandler.handledRequests.single()
            assertEquals("chat.githubpr.list.load", request.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            val devMessage = request.devMessage.orEmpty()
            assertTrue(devMessage.contains(CacConnectionDiagnostic.TRANSPORT_IO.name), "devMessage: $devMessage")
            assertTrue(devMessage.contains(OperationErrorType.HTTP_5XX.name), "devMessage: $devMessage")
            assertFalse(devMessage.contains("500"), "devMessage: $devMessage")
        }

    @Test
    fun detailUnexpectedFailure_reportsExceptional_uiStateUnchanged() =
        runTest {
            val throwingPort = DetailThrowingPort(port)
            viewModel =
                GitHubPrViewerViewModel(
                    FetchChatSessionPullRequestsUseCase(bindingStore, FetchSessionLinkedPullRequestsUseCase(throwingPort)),
                    FetchChatSessionPullRequestDetailUseCase(
                        bindingStore,
                        FetchGitHubSessionPullRequestDetailUseCase(throwingPort),
                    ),
                    MergeChatSessionPullRequestUseCase(bindingStore, MergeGitHubPullRequestUseCase(throwingPort)),
                    errorHandler,
                )
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            assertEquals(
                GitHubPrViewerScreenState.Failed(GitHubPrViewerFailureUi.DaemonError),
                viewModel.uiState.value,
            )
            val request = errorHandler.handledRequests.single()
            assertEquals("chat.githubpr.detail.load", request.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, request.classification)
            assertEquals("GitHub PR detail load failed unexpectedly", request.devMessage)
            assertTrue(request.cause is IllegalStateException)
        }

    @Test
    fun mergeUnexpectedFailure_reportsExceptional_uiStateUnchanged() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            assertTrue(errorHandler.handledRequests.isEmpty())
            port.throwUnexpected = true
            viewModel.onMerge()
            advanceUntilIdle()
            assertEquals(
                GitHubPrViewerScreenState.Failed(GitHubPrViewerFailureUi.DaemonError),
                viewModel.uiState.value,
            )
            val request = errorHandler.handledRequests.single()
            assertEquals("chat.githubpr.merge", request.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, request.classification)
            assertEquals("GitHub PR merge failed unexpectedly", request.devMessage)
            assertTrue(request.cause is IllegalStateException)
        }

    @Test
    fun switchingChats_doesNotPublishStaleEmpty() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.EMPTY_CHAT_ID, GitHubPrFixtures.EMPTY_SESSION_ID)
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.EMPTY_CHAT_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            val ready = viewModel.uiState.value as GitHubPrViewerScreenState.Ready
            assertEquals(GitHubPrFixtures.mergeReadyPullRequest.title, ready.content.header.title)
        }

    @Test
    fun blockedMerge_doesNotForceMergeAndKeepsBlockedState() =
        runTest {
            val blockedSessionId = "session-pr-blocked"
            port.seed(
                blockedSessionId,
                GitHubPrFixtures.mergeBlockedPullRequest,
                GitHubPrFixtures.mergeReadyDiffs,
                GitHubPrFixtures.failingChecksAndReview,
            )
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, blockedSessionId)
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            viewModel.onMerge()
            advanceUntilIdle()
            val ready = viewModel.uiState.value as GitHubPrViewerScreenState.Ready
            assertTrue(ready.content.merge is GitHubPrMergeContentUi.Blocked)
            assertEquals(GitHubPrFixtures.mergeBlockedPullRequest.title, ready.content.header.title)
        }

    @Test
    fun missingChat_isFailed() =
        runTest {
            collectUiState()
            viewModel.load(null)
            advanceUntilIdle()
            assertEquals(
                GitHubPrViewerScreenState.Failed(GitHubPrViewerFailureUi.MissingChat),
                viewModel.uiState.value,
            )
        }

    private fun TestScope.collectUiState() {
        backgroundScope.launch { viewModel.uiState.collect { } }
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

/** Delegates to [delegate] except the detail fetch, which throws (ENC-1090 detail-site coverage). */
private class DetailThrowingPort(
    private val delegate: FakeGitHubPrPort,
) : GitHubPrPort {
    override suspend fun fetchSessionLinkedPullRequests(sessionId: String): GitHubPrResult<List<GitHubPullRequest>> =
        delegate.fetchSessionLinkedPullRequests(sessionId)

    override suspend fun fetchPullRequest(ref: GitHubSessionPullRequestRef): GitHubPrResult<GitHubPullRequest> =
        delegate.fetchPullRequest(ref)

    override suspend fun fetchFileDiffs(ref: GitHubSessionPullRequestRef): GitHubPrResult<List<GitHubFileDiff>> =
        delegate.fetchFileDiffs(ref)

    override suspend fun fetchChecksAndReviewState(
        ref: GitHubSessionPullRequestRef,
    ): GitHubPrResult<GitHubPullRequestReviewSnapshot> = delegate.fetchChecksAndReviewState(ref)

    override suspend fun fetchSessionPullRequestDetail(
        ref: GitHubSessionPullRequestRef,
    ): GitHubPrResult<GitHubSessionPullRequestDetail> = throw IllegalStateException("unexpected detail failure")

    override suspend fun mergePullRequest(ref: GitHubSessionPullRequestRef): GitHubPrResult<GitHubPullRequest> =
        delegate.mergePullRequest(ref)
}
