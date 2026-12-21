package com.browntowndev.enclave.feature.chat.githubpr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.cac.FetchChatSessionPullRequestDetailUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchChatSessionPullRequestsUseCase
import com.browntowndev.enclave.application.usecase.cac.MergeChatSessionPullRequestUseCase
import com.browntowndev.enclave.core.ui.cac.GitHubPrViewerContentUi
import com.browntowndev.enclave.core.ui.cac.toViewerUi
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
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
        private val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        private val session = MutableStateFlow<GitHubPrViewerSession>(GitHubPrViewerSession.Loading())
        val uiState: StateFlow<GitHubPrViewerScreenState> =
            session
                .map { current ->
                    when (current) {
                        is GitHubPrViewerSession.Loading -> GitHubPrViewerScreenState.Loading
                        is GitHubPrViewerSession.Empty -> GitHubPrViewerScreenState.Empty
                        is GitHubPrViewerSession.Loaded ->
                            GitHubPrViewerScreenState.Ready(
                                current.detail.toViewerUi(current.expandedPaths),
                            )
                        is GitHubPrViewerSession.Failed ->
                            GitHubPrViewerScreenState.Failed(current.reason)
                    }
                }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5_000),
                    initialValue = GitHubPrViewerScreenState.Loading,
                )

        private var loadJob: Job? = null

        fun load(chatId: String?) {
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
                            is GitHubPrResult.Failure -> {
                                reportFailure(GITHUB_PR_MERGE_OPERATION, result, "GitHub PR merge failed")
                                fail(loaded.chatId, result.toFailure())
                            }
                            GitHubPrResult.InvalidInput,
                            GitHubPrResult.NotFound,
                            GitHubPrResult.NotConnected,
                            GitHubPrResult.NoBoundRepository,
                            GitHubPrResult.NoHeadBranch,
                            -> fail(loaded.chatId, result.toFailure())
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        errorHandler.handleExceptional(
                            operationName = GITHUB_PR_MERGE_OPERATION,
                            cause = error,
                            devMessage = "GitHub PR merge failed unexpectedly",
                        )
                        fail(loaded.chatId, GitHubPrViewerFailureUi.DaemonError)
                    }
                }
        }

        private suspend fun loadSession(chatId: String) {
            try {
                when (val listed = fetchChatPullRequests(chatId)) {
                    is GitHubPrResult.Success -> {
                        val selected = listed.value.preferredPullRequest()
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
                    is GitHubPrResult.MergeBlocked -> fail(chatId, GitHubPrViewerFailureUi.DaemonError)
                    is GitHubPrResult.Failure -> {
                        reportFailure(GITHUB_PR_LIST_LOAD_OPERATION, listed, "GitHub PR list load failed")
                        fail(chatId, listed.toFailure())
                    }
                    GitHubPrResult.InvalidInput,
                    GitHubPrResult.NotFound,
                    GitHubPrResult.NotConnected,
                    GitHubPrResult.NoBoundRepository,
                    GitHubPrResult.NoHeadBranch,
                    -> fail(chatId, listed.toFailure())
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                errorHandler.handleExceptional(
                    operationName = GITHUB_PR_LIST_LOAD_OPERATION,
                    cause = error,
                    devMessage = "GitHub PR list load failed unexpectedly",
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
                    is GitHubPrResult.MergeBlocked -> fail(chatId, GitHubPrViewerFailureUi.DaemonError)
                    is GitHubPrResult.Failure -> {
                        reportFailure(GITHUB_PR_DETAIL_LOAD_OPERATION, detail, "GitHub PR detail load failed")
                        fail(chatId, detail.toFailure())
                    }
                    GitHubPrResult.InvalidInput,
                    GitHubPrResult.NotFound,
                    GitHubPrResult.NotConnected,
                    GitHubPrResult.NoBoundRepository,
                    GitHubPrResult.NoHeadBranch,
                    -> fail(chatId, detail.toFailure())
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                errorHandler.handleExceptional(
                    operationName = GITHUB_PR_DETAIL_LOAD_OPERATION,
                    cause = error,
                    devMessage = "GitHub PR detail load failed unexpectedly",
                )
                fail(chatId, GitHubPrViewerFailureUi.DaemonError)
            }
        }

        /**
         * ENC-1090: a typed daemon/transport failure records one exceptional
         * failure at this boundary; NOT_CONFIGURED is a missing precondition,
         * not a bug, and stays unreported (mirrors settings.github). UI state
         * is unchanged by reporting.
         */
        private fun reportFailure(
            operationName: String,
            failure: GitHubPrResult.Failure,
            label: String,
        ) {
            if (failure.diagnostic == CacConnectionDiagnostic.NOT_CONFIGURED) return
            val devMessage = "$label: diagnostic=${failure.diagnostic} errorType=${failure.errorType}"
            errorHandler.handleExceptional(
                operationName = operationName,
                cause = IllegalStateException(devMessage),
                devMessage = devMessage,
                errorType = failure.errorType,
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
        }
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
