package com.browntowndev.enclave.feature.chat.githubpr

import com.browntowndev.enclave.application.usecase.cac.FetchChatSessionPullRequestDetailUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchChatSessionPullRequestsUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchGitHubSessionPullRequestDetailUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchSessionLinkedPullRequestsUseCase
import com.browntowndev.enclave.application.usecase.cac.MergeChatSessionPullRequestUseCase
import com.browntowndev.enclave.application.usecase.cac.MergeGitHubPullRequestUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeGitHubPrPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.cac.GitHubPrLifecycleUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrMergeContentUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrPositionUi
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestRef
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.feature.chat.CacAccessUi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class GitHubPrViewerViewModelTest {
    private lateinit var port: FakeGitHubPrPort
    private lateinit var bindingStore: FakeCacChatBindingStorePort
    private lateinit var entitlementPort: FakeEntitlementPort
    private val errorHandler = FakeViewModelErrorHandler()
    private lateinit var viewModel: GitHubPrViewerViewModel

    @BeforeEach
    fun setup() {
        port = FakeGitHubPrPort()
        bindingStore = FakeCacChatBindingStorePort()
        entitlementPort = FakeEntitlementPort(EntitlementState.Entitled())
        errorHandler.handledRequests.clear()
        viewModel = viewerViewModel()
    }

    private fun viewerViewModel(): GitHubPrViewerViewModel =
        GitHubPrViewerViewModel(
            FetchChatSessionPullRequestsUseCase(bindingStore, FetchSessionLinkedPullRequestsUseCase(port)),
            FetchChatSessionPullRequestDetailUseCase(bindingStore, FetchGitHubSessionPullRequestDetailUseCase(port)),
            MergeChatSessionPullRequestUseCase(bindingStore, MergeGitHubPullRequestUseCase(port)),
            ObserveEntitlementStateUseCase(entitlementPort),
            errorHandler,
        )

    @Test
    fun boundChat_loadsMergeReadyPullRequest() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            val ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            assertEquals(GitHubPrFixtures.mergeReadyPullRequest.title, ready.content.header.title)
            assertEquals(GitHubPrMergeContentUi.Ready, ready.content.merge)
        }

    @Test
    fun numberedLoad_filesStartCollapsed() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            val ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            assertTrue(ready.content.rows.isNotEmpty())
            assertTrue(ready.content.rows.none { it.expanded })
        }

    @Test
    fun numberedLoad_amongMany_showsListPosition() =
        runTest {
            seedSecondLinkedPullRequest()
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, 44)
            advanceUntilIdle()
            val ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            assertEquals(44, ready.content.header.number)
            assertEquals(GitHubPrPositionUi(index = 2, total = 2), ready.content.header.position)
        }

    @Test
    fun numberedLoad_listFailure_keepsDetailWithoutPosition() =
        runTest {
            seedSecondLinkedPullRequest()
            port.linkedFetchFailure =
                GitHubPrResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            val ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            assertEquals(GitHubPrFixtures.mergeReadyPullRequest.title, ready.content.header.title)
            assertNull(ready.content.header.position)
        }

    @Test
    fun nullNumber_singleLinked_loadsIt() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, null)
            advanceUntilIdle()
            val ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            assertEquals(GitHubPrFixtures.mergeReadyRef.number, ready.content.header.number)
            assertNull(ready.content.header.position)
        }

    @Test
    fun nullNumber_manyLinked_showsEmpty() =
        runTest {
            seedSecondLinkedPullRequest()
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, null)
            advanceUntilIdle()
            assertEquals(
                GitHubPrViewerScreenState.Empty,
                viewModel.uiState.value.screen,
            )
        }

    @Test
    fun emptySession_loadsEmptyState() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.EMPTY_CHAT_ID, GitHubPrFixtures.EMPTY_SESSION_ID)
            viewModel.load(GitHubPrFixtures.EMPTY_CHAT_ID, null)
            advanceUntilIdle()
            assertEquals(
                GitHubPrViewerScreenState.Empty,
                viewModel.uiState.value.screen,
            )
        }

    @Test
    fun mergeReady_mergesAndRefreshesMergedState() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            viewModel.onMerge()
            advanceUntilIdle()
            val ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            assertEquals(GitHubPrLifecycleUi.Merged, ready.content.header.state)
            assertTrue(ready.content.merge is GitHubPrMergeContentUi.Blocked)
        }

    @Test
    fun mergeReady_ignoresRepeatedMergeTaps() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            viewModel.onMerge()
            viewModel.onMerge()
            advanceUntilIdle()
            val ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            assertEquals(GitHubPrLifecycleUi.Merged, ready.content.header.state)
            assertTrue(ready.content.merge is GitHubPrMergeContentUi.Blocked)
        }

    @Test
    fun mergeRefresh_keepsExpansionState() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            val path = GitHubPrFixtures.mergeReadyDiffs.first().path
            viewModel.onToggleExpanded(path)
            viewModel.onMerge()
            advanceUntilIdle()
            val ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            val expanded = ready.content.rows.first { it.path == path }
            assertTrue(expanded.expanded)
            assertTrue(ready.content.rows.filter { it.path != path }.none { it.expanded })
        }

    @Test
    fun mergeRefresh_reloadsSameNumberWithPosition() =
        runTest {
            seedSecondLinkedPullRequest()
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            viewModel.onMerge()
            advanceUntilIdle()
            val ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            assertEquals(GitHubPrFixtures.mergeReadyRef.number, ready.content.header.number)
            assertEquals(GitHubPrLifecycleUi.Merged, ready.content.header.state)
            assertEquals(GitHubPrPositionUi(index = 1, total = 2), ready.content.header.position)
        }

    @Test
    fun unexpectedFailure_isDaemonError() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            port.throwUnexpected = true
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            assertEquals(
                GitHubPrViewerScreenState.Failed(GitHubPrViewerFailureUi.DaemonError),
                viewModel.uiState.value.screen,
            )
            val request = errorHandler.handledRequests.single()
            assertEquals("chat.githubpr.detail.load", request.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, request.classification)
            assertEquals("GitHub PR detail load failed unexpectedly", request.devMessage)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertTrue(request.cause is IllegalStateException)
        }

    @Test
    fun listFailure_reportsExceptionalWithDiagnosticAndErrorType_uiStateUnchanged() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            port.failure =
                GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, OperationErrorType.HTTP_5XX)
            viewModel.load(GitHubPrFixtures.CHAT_ID, null)
            advanceUntilIdle()
            assertEquals(
                GitHubPrViewerScreenState.Failed(GitHubPrViewerFailureUi.DaemonError),
                viewModel.uiState.value.screen,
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
    fun numberedLoad_typedListFailure_recordsExceptionalAndKeepsDetail() =
        runTest {
            seedSecondLinkedPullRequest()
            port.linkedFetchFailure =
                GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, OperationErrorType.HTTP_5XX)
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            val ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            assertEquals(GitHubPrFixtures.mergeReadyPullRequest.title, ready.content.header.title)
            assertNull(ready.content.header.position)
            val request = errorHandler.handledRequests.single()
            assertEquals("chat.githubpr.list.load", request.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertTrue(request.devMessage.orEmpty().contains(CacConnectionDiagnostic.TRANSPORT_IO.name))
        }

    @Test
    fun mergeDuringPositionFetch_keepsSwitcherPosition() =
        runTest {
            seedSecondLinkedPullRequest()
            val linkedGate = CompletableDeferred<Unit>()
            port.linkedFetchGate = linkedGate
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            var ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            assertNull(ready.content.header.position)

            val detailGate = CompletableDeferred<Unit>()
            port.detailFetchGate = detailGate
            viewModel.onMerge()
            runCurrent()
            // Position lands while the merge reload is in flight.
            linkedGate.complete(Unit)
            runCurrent()
            ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            assertEquals(GitHubPrPositionUi(index = 1, total = 2), ready.content.header.position)

            detailGate.complete(Unit)
            advanceUntilIdle()
            ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            assertEquals(GitHubPrLifecycleUi.Merged, ready.content.header.state)
            assertEquals(GitHubPrPositionUi(index = 1, total = 2), ready.content.header.position)
        }

    @Test
    fun detailUnexpectedFailure_reportsExceptional_uiStateUnchanged() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            port.throwOnDetail = true
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            assertEquals(
                GitHubPrViewerScreenState.Failed(GitHubPrViewerFailureUi.DaemonError),
                viewModel.uiState.value.screen,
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
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            assertTrue(errorHandler.handledRequests.isEmpty())
            port.throwUnexpected = true
            viewModel.onMerge()
            advanceUntilIdle()
            assertEquals(
                GitHubPrViewerScreenState.Failed(GitHubPrViewerFailureUi.DaemonError),
                viewModel.uiState.value.screen,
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
            viewModel.load(GitHubPrFixtures.EMPTY_CHAT_ID, null)
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            val ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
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
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeBlockedRef.number)
            advanceUntilIdle()
            viewModel.onMerge()
            advanceUntilIdle()
            val ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            assertTrue(ready.content.merge is GitHubPrMergeContentUi.Blocked)
            assertEquals(GitHubPrFixtures.mergeBlockedPullRequest.title, ready.content.header.title)
        }

    @Test
    fun signedOut_loadDoesNotFetchPullRequests() =
        runTest {
            entitlementPort.setEntitlementState(EntitlementState.SignedOut)
            viewModel = viewerViewModel()
            collectUiState()
            runCurrent()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            assertEquals(CacAccessUi.Hidden, viewModel.uiState.value.access)
            assertTrue(viewModel.uiState.value.signedOut)
            assertEquals(GitHubPrViewerScreenState.Loading, viewModel.uiState.value.screen)
            assertEquals(0, port.linkedFetchCount)
        }

    @Test
    fun notEntitled_loadDoesNotFetchPullRequests() =
        runTest {
            entitlementPort.setEntitlementState(EntitlementState.NotEntitled)
            viewModel = viewerViewModel()
            collectUiState()
            runCurrent()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            assertEquals(CacAccessUi.Paywall, viewModel.uiState.value.access)
            assertFalse(viewModel.uiState.value.signedOut)
            assertEquals(GitHubPrViewerScreenState.Loading, viewModel.uiState.value.screen)
            assertEquals(0, port.linkedFetchCount)
        }

    @Test
    fun signedOut_onMergeDoesNotMerge() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            val ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            assertEquals(GitHubPrMergeContentUi.Ready, ready.content.merge)
            entitlementPort.setEntitlementState(EntitlementState.SignedOut)
            runCurrent()
            viewModel.onMerge()
            advanceUntilIdle()
            assertEquals(0, port.mergeCallCount)
            assertTrue(viewModel.uiState.value.signedOut)
            assertEquals(GitHubPrViewerScreenState.Loading, viewModel.uiState.value.screen)
        }

    @Test
    fun notEntitled_onMergeDoesNotMerge() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            val ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            assertEquals(GitHubPrMergeContentUi.Ready, ready.content.merge)
            entitlementPort.setEntitlementState(EntitlementState.NotEntitled)
            runCurrent()
            viewModel.onMerge()
            advanceUntilIdle()
            assertEquals(0, port.mergeCallCount)
            assertEquals(CacAccessUi.Paywall, viewModel.uiState.value.access)
            assertEquals(GitHubPrViewerScreenState.Loading, viewModel.uiState.value.screen)
        }

    @Test
    fun entitlementLostMidFlight_publishesNoReadyOrEmpty() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            val gate = CompletableDeferred<Unit>()
            port.linkedFetchGate = gate
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            runCurrent()
            assertEquals(1, port.linkedFetchCount)
            entitlementPort.setEntitlementState(EntitlementState.SignedOut)
            runCurrent()
            gate.complete(Unit)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.signedOut)
            assertEquals(GitHubPrViewerScreenState.Loading, viewModel.uiState.value.screen)
        }

    @Test
    fun entitlementRegained_refetchesLoadedChat() =
        runTest {
            collectUiState()
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            assertEquals(1, port.linkedFetchCount)
            assertTrue(viewModel.uiState.value.screen is GitHubPrViewerScreenState.Ready)
            entitlementPort.setEntitlementState(EntitlementState.SignedOut)
            runCurrent()
            entitlementPort.setEntitlementState(EntitlementState.Entitled())
            runCurrent()
            viewModel.load(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.mergeReadyRef.number)
            advanceUntilIdle()
            assertEquals(2, port.linkedFetchCount)
            val ready = viewModel.uiState.value.screen as GitHubPrViewerScreenState.Ready
            assertEquals(GitHubPrFixtures.mergeReadyPullRequest.title, ready.content.header.title)
        }

    @Test
    fun missingChat_isFailed() =
        runTest {
            collectUiState()
            viewModel.load(null, null)
            advanceUntilIdle()
            assertEquals(
                GitHubPrViewerScreenState.Failed(GitHubPrViewerFailureUi.MissingChat),
                viewModel.uiState.value.screen,
            )
        }

    /** Links a second PR (#44) after the seeded #42 on the default session. */
    private fun seedSecondLinkedPullRequest() {
        port.seed(
            GitHubPrFixtures.SESSION_ID,
            GitHubPrFixtures.mergeReadyPullRequest.copy(
                ref = GitHubPullRequestRef(GitHubPrFixtures.REPO_SLUG, 44),
                title = "Second linked PR",
            ),
            GitHubPrFixtures.mergeReadyDiffs,
            GitHubPrFixtures.passingChecksAndReview,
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
