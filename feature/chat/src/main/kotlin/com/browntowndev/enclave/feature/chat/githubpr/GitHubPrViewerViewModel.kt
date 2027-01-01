package com.browntowndev.enclave.feature.chat.githubpr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.cac.FetchChatSessionPullRequestDetailUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchChatSessionPullRequestsUseCase
import com.browntowndev.enclave.application.usecase.cac.MergeChatSessionPullRequestUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.core.ui.cac.GitHubPrPositionUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrViewerContentUi
import com.browntowndev.enclave.core.ui.cac.reportCacFailure
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.feature.chat.handleChatExceptionalFailure
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.toUi
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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
        private val sessionPublisher = GitHubPrViewerSessionPublisher()
        val uiState: StateFlow<GitHubPrViewerUiState> =
            combine(sessionPublisher.screenState, observeEntitlementState()) { screen, entitlement ->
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
                        sessionPublisher.publish(GitHubPrViewerSession.Loading())
                    }
                    wasLive = liveNow
                }
                .launchIn(viewModelScope)
        }

        fun load(
            chatId: String?,
            prNumber: Int?,
        ) {
            if (observeEntitlementState().value.toCacAccess() != CacAccess.Live) return
            val normalized = chatId?.trim().orEmpty()
            if (normalized.isEmpty()) {
                loadJob?.cancel()
                sessionPublisher.publish(GitHubPrViewerSession.Failed(GitHubPrViewerFailureUi.MissingChat, prNumber = prNumber))
                return
            }
            val current = sessionPublisher.session.value
            if (normalized == current.chatId && prNumber == current.prNumber && current !is GitHubPrViewerSession.Failed) {
                return
            }
            loadJob?.cancel()
            sessionPublisher.publish(GitHubPrViewerSession.Loading(normalized, prNumber))
            loadJob = viewModelScope.launch { loadSession(normalized, prNumber) }
        }

        fun onToggleExpanded(path: String) {
            val loaded = sessionPublisher.session.value as? GitHubPrViewerSession.Loaded ?: return
            val expandedPaths =
                if (path in loaded.expandedPaths) {
                    loaded.expandedPaths - path
                } else {
                    loaded.expandedPaths + path
                }
            sessionPublisher.publish(loaded.copy(expandedPaths = expandedPaths))
        }

        fun onMerge() {
            if (observeEntitlementState().value.toCacAccess() != CacAccess.Live) return
            val loaded = sessionPublisher.session.value as? GitHubPrViewerSession.Loaded ?: return
            if (loaded.merging || !loaded.detail.pullRequest.canMerge()) {
                return
            }
            sessionPublisher.publish(loaded.copy(merging = true))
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
                                    position = loaded.position,
                                )
                            GitHubPrResult.InvalidInput,
                            GitHubPrResult.NotFound,
                            GitHubPrResult.NotConnected,
                            GitHubPrResult.NoBoundRepository,
                            GitHubPrResult.NoHeadBranch,
                            is GitHubPrResult.Failure,
                            -> failFromResult(
                                loaded.chatId,
                                result,
                                GITHUB_PR_MERGE_OPERATION,
                                "GitHub PR merge failed",
                                loaded.detail.pullRequest.ref.number,
                            )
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
                        fail(loaded.chatId, GitHubPrViewerFailureUi.DaemonError, loaded.detail.pullRequest.ref.number)
                    }
                }
        }

        /**
         * Numbered loads fetch the detail first (its failure mapping is
         * unchanged), then best-effort fetch the list for the position
         * subtitle (ENC-1428): a list failure leaves the detail loaded
         * with no position. Legacy number-less loads resolve through the
         * list: exactly one PR loads it, zero or many show Empty — no
         * silent preferred selection remains.
         */
        private suspend fun loadSession(
            chatId: String,
            prNumber: Int?,
        ) {
            if (prNumber != null) {
                loadDetail(chatId = chatId, number = prNumber, expandedPaths = emptySet(), position = null)
                if (sessionPublisher.session.value is GitHubPrViewerSession.Loaded) {
                    publishPosition(chatId, prNumber)
                }
                return
            }
            when (val listed = fetchLinkedPullRequests(chatId)) {
                null -> fail(chatId, GitHubPrViewerFailureUi.DaemonError, prNumber)
                is GitHubPrResult.Success -> {
                    if (sessionPublisher.session.value.chatId != chatId) return
                    val single = listed.value.singleOrNull()
                    if (single == null) {
                        sessionPublisher.publish(GitHubPrViewerSession.Empty(chatId))
                    } else {
                        loadDetail(
                            chatId = chatId,
                            number = single.ref.number,
                            expandedPaths = emptySet(),
                            position = null,
                        )
                    }
                }
                is GitHubPrResult.MergeBlocked,
                GitHubPrResult.InvalidInput,
                GitHubPrResult.NotFound,
                GitHubPrResult.NotConnected,
                GitHubPrResult.NoBoundRepository,
                GitHubPrResult.NoHeadBranch,
                is GitHubPrResult.Failure,
                -> failFromResult(chatId, listed, GITHUB_PR_LIST_LOAD_OPERATION, "GitHub PR list load failed", prNumber)
            }
        }

        /** Linked-list fetch (ENC-1428): null only after an unexpected exception was reported. */
        private suspend fun fetchLinkedPullRequests(chatId: String): GitHubPrResult<List<GitHubPullRequest>>? =
            try {
                fetchChatPullRequests(chatId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                reportUnexpected(
                    GITHUB_PR_LIST_LOAD_OPERATION,
                    chatId,
                    error,
                    "GitHub PR list load failed unexpectedly",
                )
                null
            }

        /**
         * Best-effort position publish (ENC-1428): any list failure keeps
         * the loaded detail without a subtitle. Typed failures record one
         * exceptional outcome like [failFromResult]; other non-success
         * results stay unreported, matching the legacy list mapping.
         */
        private suspend fun publishPosition(
            chatId: String,
            number: Int,
        ) {
            val listed = fetchLinkedPullRequests(chatId) ?: return
            if (listed is GitHubPrResult.Failure) {
                if (sessionPublisher.session.value.chatId == chatId) {
                    errorHandler.reportCacFailure(
                        GITHUB_PR_LIST_LOAD_OPERATION,
                        "GitHub PR list load failed",
                        listed.diagnostic,
                        listed.errorType,
                    )
                }
            } else if (listed is GitHubPrResult.Success) {
                val requests = listed.value
                val index = requests.indexOfFirst { it.ref.number == number }
                val position =
                    if (index >= 0 && requests.size > 1) {
                        GitHubPrPositionUi(index = index + 1, total = requests.size)
                    } else {
                        null
                    }
                val matching =
                    (sessionPublisher.session.value as? GitHubPrViewerSession.Loaded)
                        ?.takeIf {
                            it.chatId == chatId && it.detail.pullRequest.ref.number == number
                        }
                if (position != null && matching != null) {
                    sessionPublisher.publish(matching.copy(position = position))
                }
            }
        }

        private suspend fun loadDetail(
            chatId: String,
            number: Int,
            expandedPaths: Set<String>,
            position: GitHubPrPositionUi?,
        ) {
            try {
                when (val detail = fetchChatPullRequestDetail(chatId, number)) {
                    is GitHubPrResult.Success -> {
                        if (sessionPublisher.session.value.chatId != chatId) return
                        // Resolve position at publish time (ENC-1428): a merge reload keeps a
                        // position that landed while the merge was in flight.
                        val current =
                            (sessionPublisher.session.value as? GitHubPrViewerSession.Loaded)
                                ?.takeIf { it.detail.pullRequest.ref.number == number }
                        sessionPublisher.publish(GitHubPrViewerSession.Loaded(
                                chatId = chatId,
                                detail = detail.value,
                                expandedPaths = expandedPaths,
                                position = position ?: current?.position,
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
                    -> failFromResult(chatId, detail, GITHUB_PR_DETAIL_LOAD_OPERATION, "GitHub PR detail load failed", number)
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
                fail(chatId, GitHubPrViewerFailureUi.DaemonError, number)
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
            prNumber: Int?,
        ) {
            if (sessionPublisher.session.value.chatId != chatId) return
            if (result is GitHubPrResult.Failure) {
                errorHandler.reportCacFailure(operationName, label, result.diagnostic, result.errorType)
            }
            val reason =
                if (result is GitHubPrResult.MergeBlocked) {
                    GitHubPrViewerFailureUi.DaemonError
                } else {
                    result.toFailure()
                }
            sessionPublisher.publish(GitHubPrViewerSession.Failed(reason, chatId, prNumber))
        }

        private fun reportUnexpected(
            operationName: String,
            chatId: String,
            error: Exception,
            devMessage: String,
        ) {
            if (sessionPublisher.session.value.chatId != chatId) return
            errorHandler.handleChatExceptionalFailure(
                operationName = operationName,
                cause = error,
                devMessage = devMessage,
            )
        }

        private fun fail(
            chatId: String,
            reason: GitHubPrViewerFailureUi,
            prNumber: Int?,
        ) {
            if (sessionPublisher.session.value.chatId != chatId) return
            sessionPublisher.publish(GitHubPrViewerSession.Failed(reason, chatId, prNumber))
        }

    }

/** Presentation state for the pull-request viewer route, including CAC access. */
data class GitHubPrViewerUiState(
    val access: CacAccessUi = CacAccessUi.Hidden,
    val signedOut: Boolean = false,
    val screen: GitHubPrViewerScreenState = GitHubPrViewerScreenState.Loading,
)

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

internal sealed interface GitHubPrViewerSession {
    val chatId: String?
    val prNumber: Int?

    data class Loading(
        override val chatId: String? = null,
        override val prNumber: Int? = null,
    ) : GitHubPrViewerSession

    data class Empty(
        override val chatId: String,
        override val prNumber: Int? = null,
    ) : GitHubPrViewerSession

    data class Loaded(
        override val chatId: String,
        val detail: GitHubSessionPullRequestDetail,
        val expandedPaths: Set<String>,
        val merging: Boolean = false,
        /** 1-based list position for the subtitle switcher (ENC-1428); null when unknown or single. */
        val position: GitHubPrPositionUi? = null,
    ) : GitHubPrViewerSession {
        override val prNumber: Int
            get() = detail.pullRequest.ref.number
    }

    data class Failed(
        val reason: GitHubPrViewerFailureUi,
        override val chatId: String? = null,
        override val prNumber: Int? = null,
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
