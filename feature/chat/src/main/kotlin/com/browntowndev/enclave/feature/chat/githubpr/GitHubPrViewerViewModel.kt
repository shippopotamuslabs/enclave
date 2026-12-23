package com.browntowndev.enclave.feature.chat.githubpr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.cac.FetchChatSessionPullRequestDetailUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchChatSessionPullRequestsUseCase
import com.browntowndev.enclave.application.usecase.cac.MergeChatSessionPullRequestUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.core.ui.cac.GitHubPrViewerContentUi
import com.browntowndev.enclave.core.ui.cac.reportCacFailure
import com.browntowndev.enclave.core.ui.cac.toViewerUi
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.toUi
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

internal const val GITHUB_PR_LIST_LOAD_OPERATION = "chat.githubpr.list.load"
internal const val GITHUB_PR_DETAIL_LOAD_OPERATION = "chat.githubpr.detail.load"
internal const val GITHUB_PR_MERGE_OPERATION = "chat.githubpr.merge"

/** Loads the chat session's pull request and runs merge when GitHub reports it ready (ENC-1069). */
// ENC-943 (TooManyFunctions): Cohesive component surface; delegates own the internal logic.
@Suppress("TooManyFunctions")
@HiltViewModel
class GitHubPrViewerViewModel
    @Inject
    constructor(
        private val fetchChatPullRequests: FetchChatSessionPullRequestsUseCase,
        private val fetchChatPullRequestDetail: FetchChatSessionPullRequestDetailUseCase,
        private val mergeChatPullRequest: MergeChatSessionPullRequestUseCase,
        private val observeEntitlementState: ObserveEntitlementStateUseCase,
        private val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        private val session = MutableStateFlow<GitHubPrViewerSession>(GitHubPrViewerSession.Loading())
        private val screenState = MutableStateFlow<GitHubPrViewerScreenState>(GitHubPrViewerScreenState.Loading)
        val uiState: StateFlow<GitHubPrViewerUiState> =
            combine(screenState, observeEntitlementState()) { screen, entitlement ->
                GitHubPrViewerUiState(
                    access = entitlement.toCacAccess().toUi(),
                    signedOut = entitlement == EntitlementState.SignedOut,
                    screen = screen,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = GitHubPrViewerUiState(),
            )

        private var loadJob: Job? = null
        private var wasLive: Boolean = observeEntitlementState().value.toCacAccess() == CacAccess.Live

        init {
            observeEntitlementState()
                .map { it.toCacAccess() }
                .distinctUntilChanged()
                .onEach { access ->
                    val liveNow = access == CacAccess.Live
                    if (wasLive && !liveNow) {
                        loadJob?.cancel()
                        loadJob = null
                        publish(GitHubPrViewerSession.Loading())
                    }
                    wasLive = liveNow
                }
                .launchIn(viewModelScope)
        }

        private fun isLive(): Boolean = observeEntitlementState().value.toCacAccess() == CacAccess.Live

        fun load(chatId: String?) {
            if (!isLive()) return
            val normalized = chatId?.trim().orEmpty()
            if (normalized.isEmpty()) {
                loadJob?.cancel()
                publish(GitHubPrViewerSession.Failed(GitHubPrViewerFailureUi.MissingChat))
                return
            }
            val current = session.value
            if (normalized == current.chatId && current !is GitHubPrViewerSession.Failed) {
                return
            }
            loadJob?.cancel()
            publish(GitHubPrViewerSession.Loading(normalized))
            loadJob = viewModelScope.launch { loadSession(normalized) }
        }

        fun onToggleExpanded(path: String) {
            val loaded = session.value as? GitHubPrViewerSession.Loaded ?: return
            val expandedPaths =
                if (path in loaded.expandedPaths) {
                    loaded.expandedPaths - path
                } else {
                    loaded.expandedPaths + path
                }
            publish(loaded.copy(expandedPaths = expandedPaths))
        }

        fun onMerge() {
            if (!isLive()) return
            val loaded = session.value as? GitHubPrViewerSession.Loaded ?: return
            if (loaded.merging || !loaded.detail.pullRequest.canMerge()) {
                return
            }
            publish(loaded.copy(merging = true))
            loadJob =
                viewModelScope.launch {
                    try {
                        when (
                            val result =
                                mergeChatPullRequest(loaded.chatId, loaded.detail.pullRequest.ref.number)
                        ) {
                            is GitHubPrResult.Success, is GitHubPrResult.MergeBlocked ->
                                loadDetail(
                                    chatId = loaded.chatId,
                                    number = loaded.detail.pullRequest.ref.number,
                                    expandedPaths = loaded.expandedPaths,
                                    expandAllIfUninitialized = false,
                                )
                            GitHubPrResult.InvalidInput,
                            GitHubPrResult.NotFound,
                            GitHubPrResult.NotConnected,
                            GitHubPrResult.NoBoundRepository,
                            GitHubPrResult.NoHeadBranch,
                            is GitHubPrResult.Failure,
                            -> failFromResult(loaded.chatId, result, GITHUB_PR_MERGE_OPERATION, "GitHub PR merge failed")
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        reportUnexpected(
                            GITHUB_PR_MERGE_OPERATION,
                            loaded.chatId,
                            error,
                            "GitHub PR merge failed unexpectedly",
                        )
                        fail(loaded.chatId, GitHubPrViewerFailureUi.DaemonError)
                    }
                }
        }

        private suspend fun onListedSuccess(
            chatId: String,
            requests: List<GitHubPullRequest>,
        ) {
            val selected = requests.preferredPullRequest()
            if (selected == null) {
                if (session.value.chatId != chatId) return
                publish(GitHubPrViewerSession.Empty(chatId))
            } else {
                loadDetail(
                    chatId = chatId,
                    number = selected.ref.number,
                    expandedPaths = emptySet(),
                    expandAllIfUninitialized = true,
                )
            }
        }

        private suspend fun loadSession(chatId: String) {
            try {
                when (val listed = fetchChatPullRequests(chatId)) {
                    is GitHubPrResult.Success -> onListedSuccess(chatId, listed.value)
                    is GitHubPrResult.MergeBlocked,
                    GitHubPrResult.InvalidInput,
                    GitHubPrResult.NotFound,
                    GitHubPrResult.NotConnected,
                    GitHubPrResult.NoBoundRepository,
                    GitHubPrResult.NoHeadBranch,
                    is GitHubPrResult.Failure,
                    -> failFromResult(chatId, listed, GITHUB_PR_LIST_LOAD_OPERATION, "GitHub PR list load failed")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                reportUnexpected(
                    GITHUB_PR_LIST_LOAD_OPERATION,
                    chatId,
                    error,
                    "GitHub PR list load failed unexpectedly",
                )
                fail(chatId, GitHubPrViewerFailureUi.DaemonError)
            }
        }

        private suspend fun loadDetail(
            chatId: String,
            number: Int,
            expandedPaths: Set<String>,
            expandAllIfUninitialized: Boolean,
        ) {
            try {
                when (val detail = fetchChatPullRequestDetail(chatId, number)) {
                    is GitHubPrResult.Success -> {
                        if (session.value.chatId != chatId) return
                        val expanded =
                            if (expandAllIfUninitialized) {
                                detail.value.diffs.map { it.path }.toSet()
                            } else {
                                expandedPaths
                            }
                        publish(
                            GitHubPrViewerSession.Loaded(
                                chatId = chatId,
                                detail = detail.value,
                                expandedPaths = expanded,
                            ),
                        )
                    }
                    is GitHubPrResult.MergeBlocked,
                    GitHubPrResult.InvalidInput,
                    GitHubPrResult.NotFound,
                    GitHubPrResult.NotConnected,
                    GitHubPrResult.NoBoundRepository,
                    GitHubPrResult.NoHeadBranch,
                    is GitHubPrResult.Failure,
                    -> failFromResult(chatId, detail, GITHUB_PR_DETAIL_LOAD_OPERATION, "GitHub PR detail load failed")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                reportUnexpected(
                    GITHUB_PR_DETAIL_LOAD_OPERATION,
                    chatId,
                    error,
                    "GitHub PR detail load failed unexpectedly",
                )
                fail(chatId, GitHubPrViewerFailureUi.DaemonError)
            }
        }

        /**
         * ENC-1090: the single non-success path per operation. A typed
         * [GitHubPrResult.Failure] records one exceptional failure for the
         * current chat only (stale results stay silent, like [fail]); every
         * other non-success outcome keeps its existing UI mapping unreported.
         */
        private fun failFromResult(
            chatId: String,
            result: GitHubPrResult<*>,
            operationName: String,
            label: String,
        ) {
            if (session.value.chatId != chatId) return
            if (result is GitHubPrResult.Failure) {
                errorHandler.reportCacFailure(operationName, label, result.diagnostic, result.errorType)
            }
            val reason =
                if (result is GitHubPrResult.MergeBlocked) {
                    GitHubPrViewerFailureUi.DaemonError
                } else {
                    result.toFailure()
                }
            publish(GitHubPrViewerSession.Failed(reason, chatId))
        }

        private fun reportUnexpected(
            operationName: String,
            chatId: String,
            error: Exception,
            devMessage: String,
        ) {
            if (session.value.chatId != chatId) return
            errorHandler.handleExceptional(
                operationName = operationName,
                cause = error,
                devMessage = devMessage,
            )
        }

        private fun fail(
            chatId: String,
            reason: GitHubPrViewerFailureUi,
        ) {
            if (session.value.chatId != chatId) return
            publish(GitHubPrViewerSession.Failed(reason, chatId))
        }

        private fun publish(next: GitHubPrViewerSession) {
            session.value = next
            screenState.value = next.toScreenState()
        }
    }

/** Presentation state for the pull-request viewer route, including CAC access. */
data class GitHubPrViewerUiState(
    val access: CacAccessUi = CacAccessUi.Hidden,
    val signedOut: Boolean = false,
    val screen: GitHubPrViewerScreenState = GitHubPrViewerScreenState.Loading,
)

private fun GitHubPrViewerSession.toScreenState(): GitHubPrViewerScreenState =
    when (this) {
        is GitHubPrViewerSession.Loading -> GitHubPrViewerScreenState.Loading
        is GitHubPrViewerSession.Empty -> GitHubPrViewerScreenState.Empty
        is GitHubPrViewerSession.Loaded ->
            GitHubPrViewerScreenState.Ready(detail.toViewerUi(expandedPaths))
        is GitHubPrViewerSession.Failed -> GitHubPrViewerScreenState.Failed(reason)
    }

private fun List<GitHubPullRequest>.preferredPullRequest(): GitHubPullRequest? =
    firstOrNull { it.state == GitHubPullRequestState.OPEN } ?: firstOrNull()

private fun GitHubPrResult<*>.toFailure(): GitHubPrViewerFailureUi =
    when (this) {
        GitHubPrResult.InvalidInput -> GitHubPrViewerFailureUi.MissingChat
        GitHubPrResult.NotFound -> GitHubPrViewerFailureUi.UnknownSession
        GitHubPrResult.NotConnected -> GitHubPrViewerFailureUi.NotConnected
        GitHubPrResult.NoBoundRepository -> GitHubPrViewerFailureUi.NoBoundRepository
        GitHubPrResult.NoHeadBranch -> GitHubPrViewerFailureUi.NoHeadBranch
        is GitHubPrResult.Failure -> GitHubPrViewerFailureUi.DaemonError
        is GitHubPrResult.Success,
        is GitHubPrResult.MergeBlocked,
        -> error("toFailure maps only non-success pull-request results")
    }

private sealed interface GitHubPrViewerSession {
    val chatId: String?

    data class Loading(
        override val chatId: String? = null,
    ) : GitHubPrViewerSession

    data class Empty(
        override val chatId: String,
    ) : GitHubPrViewerSession

    data class Loaded(
        override val chatId: String,
        val detail: GitHubSessionPullRequestDetail,
        val expandedPaths: Set<String>,
        val merging: Boolean = false,
    ) : GitHubPrViewerSession

    data class Failed(
        val reason: GitHubPrViewerFailureUi,
        override val chatId: String? = null,
    ) : GitHubPrViewerSession
}

sealed interface GitHubPrViewerScreenState {
    data object Loading : GitHubPrViewerScreenState

    data object Empty : GitHubPrViewerScreenState

    data class Ready(
        val content: GitHubPrViewerContentUi,
    ) : GitHubPrViewerScreenState

    data class Failed(
        val reason: GitHubPrViewerFailureUi,
    ) : GitHubPrViewerScreenState
}

enum class GitHubPrViewerFailureUi {
    MissingChat,
    UnknownSession,
    NotConnected,
    NoBoundRepository,
    NoHeadBranch,
    DaemonError,
}
