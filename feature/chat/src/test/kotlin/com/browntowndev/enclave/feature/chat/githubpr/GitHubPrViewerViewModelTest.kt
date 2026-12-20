package com.browntowndev.enclave.feature.chat.githubpr

import com.browntowndev.enclave.application.usecase.cac.FetchChatSessionPullRequestDetailUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchChatSessionPullRequestsUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchGitHubSessionPullRequestDetailUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchSessionLinkedPullRequestsUseCase
import com.browntowndev.enclave.application.usecase.cac.MergeChatSessionPullRequestUseCase
import com.browntowndev.enclave.application.usecase.cac.MergeGitHubPullRequestUseCase
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeGitHubPrPort
import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.cac.GitHubPrLifecycleUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrLoadUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrMergeContentUi
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
    private lateinit var viewModel: GitHubPrViewerViewModel

    @BeforeEach
    fun setup() {
        port = FakeGitHubPrPort()
        bindingStore = FakeCacChatBindingStorePort()
        viewModel =
            GitHubPrViewerViewModel(
                FetchChatSessionPullRequestsUseCase(bindingStore, FetchSessionLinkedPullRequestsUseCase(port)),
                FetchChatSessionPullRequestDetailUseCase(bindingStore, FetchGitHubSessionPullRequestDetailUseCase(port)),
                MergeChatSessionPullRequestUseCase(bindingStore, MergeGitHubPullRequestUseCase(port)),
            )
    }

    @Test
    fun boundChat_loadsMergeReadyPullRequest() =
        runTest {
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            val loaded = viewModel.uiState.value as GitHubPrViewerScreenState.Loaded
            val ready = loaded.load as GitHubPrLoadUi.Ready
            assertEquals(GitHubPrFixtures.mergeReadyPullRequest.title, ready.value.header.title)
            assertEquals(GitHubPrMergeContentUi.Ready, ready.value.merge)
        }

    @Test
    fun emptySession_loadsEmptyState() =
        runTest {
            seedBinding(GitHubPrFixtures.EMPTY_CHAT_ID, GitHubPrFixtures.EMPTY_SESSION_ID)
            viewModel.load(GitHubPrFixtures.EMPTY_CHAT_ID)
            advanceUntilIdle()
            assertEquals(
                GitHubPrViewerScreenState.Loaded(GitHubPrLoadUi.Empty),
                viewModel.uiState.value,
            )
        }

    @Test
    fun mergeReady_mergesAndRefreshesMergedState() =
        runTest {
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            viewModel.onMerge()
            advanceUntilIdle()
            val loaded = viewModel.uiState.value as GitHubPrViewerScreenState.Loaded
            val ready = loaded.load as GitHubPrLoadUi.Ready
            assertEquals(GitHubPrLifecycleUi.Merged, ready.value.header.state)
            assertTrue(ready.value.merge is GitHubPrMergeContentUi.Blocked)
        }

    @Test
    fun mergeReady_ignoresRepeatedMergeTaps() =
        runTest {
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            viewModel.onMerge()
            viewModel.onMerge()
            advanceUntilIdle()
            val loaded = viewModel.uiState.value as GitHubPrViewerScreenState.Loaded
            val ready = loaded.load as GitHubPrLoadUi.Ready
            assertEquals(GitHubPrLifecycleUi.Merged, ready.value.header.state)
            assertTrue(ready.value.merge is GitHubPrMergeContentUi.Blocked)
        }

    @Test
    fun mergeRefresh_keepsCollapsedDiffsCollapsed() =
        runTest {
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            val path = GitHubPrFixtures.mergeReadyDiffs.first().path
            viewModel.onToggleExpanded(path)
            viewModel.onMerge()
            advanceUntilIdle()
            val loaded = viewModel.uiState.value as GitHubPrViewerScreenState.Loaded
            val ready = loaded.load as GitHubPrLoadUi.Ready
            val collapsed = ready.value.diffs.first { it.path == path }
            assertFalse(collapsed.expanded)
        }

    @Test
    fun unexpectedFailure_isDaemonError() =
        runTest {
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            port.throwUnexpected = true
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            assertEquals(
                GitHubPrViewerScreenState.Failed(GitHubPrViewerFailureUi.DaemonError),
                viewModel.uiState.value,
            )
        }

    @Test
    fun switchingChats_doesNotPublishStaleEmpty() =
        runTest {
            seedBinding(GitHubPrFixtures.EMPTY_CHAT_ID, GitHubPrFixtures.EMPTY_SESSION_ID)
            seedBinding(GitHubPrFixtures.CHAT_ID, GitHubPrFixtures.SESSION_ID)
            viewModel.load(GitHubPrFixtures.EMPTY_CHAT_ID)
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            val loaded = viewModel.uiState.value as GitHubPrViewerScreenState.Loaded
            val ready = loaded.load as GitHubPrLoadUi.Ready
            assertEquals(GitHubPrFixtures.mergeReadyPullRequest.title, ready.value.header.title)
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
            seedBinding(GitHubPrFixtures.CHAT_ID, blockedSessionId)
            viewModel.load(GitHubPrFixtures.CHAT_ID)
            advanceUntilIdle()
            viewModel.onMerge()
            advanceUntilIdle()
            val loaded = viewModel.uiState.value as GitHubPrViewerScreenState.Loaded
            val ready = loaded.load as GitHubPrLoadUi.Ready
            assertTrue(ready.value.merge is GitHubPrMergeContentUi.Blocked)
            assertEquals(GitHubPrFixtures.mergeBlockedPullRequest.title, ready.value.header.title)
        }

    @Test
    fun missingChat_isFailed() =
        runTest {
            viewModel.load(null)
            advanceUntilIdle()
            assertEquals(
                GitHubPrViewerScreenState.Failed(GitHubPrViewerFailureUi.MissingChat),
                viewModel.uiState.value,
            )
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
