package com.browntowndev.enclave.feature.chat.githubpr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.cac.FetchChatSessionPullRequestDetailUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchChatSessionPullRequestsUseCase
import com.browntowndev.enclave.application.usecase.cac.MergeChatSessionPullRequestUseCase
import com.browntowndev.enclave.core.ui.cac.GitHubPrLoadUi
import com.browntowndev.enclave.core.ui.cac.GitHubPrViewerContentUi
import com.browntowndev.enclave.core.ui.cac.toViewerUi
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Loads the chat session's pull request and runs merge when GitHub reports it ready (ENC-1069). */
@HiltViewModel
class GitHubPrViewerViewModel
    @Inject
    constructor(
        private val fetchChatPullRequests: FetchChatSessionPullRequestsUseCase,
        private val fetchChatPullRequestDetail: FetchChatSessionPullRequestDetailUseCase,
        private val mergeChatPullRequest: MergeChatSessionPullRequestUseCase,
    ) : ViewModel() {
        private var session: GitHubPrViewerSession = GitHubPrViewerSession.Loading()
        private val _uiState = MutableStateFlow<GitHubPrViewerScreenState>(GitHubPrViewerScreenState.Loading)
        val uiState: StateFlow<GitHubPrViewerScreenState> = _uiState.asStateFlow()

        private var loadJob: Job? = null

        fun load(chatId: String?) {
            val normalized = chatId?.trim().orEmpty()
            if (normalized.isEmpty()) {
                loadJob?.cancel()
                publish(GitHubPrViewerSession.Failed(GitHubPrViewerFailureUi.MissingChat))
                return
            }
            if (normalized == session.chatId && session !is GitHubPrViewerSession.Failed) {
                return
            }
            loadJob?.cancel()
            publish(GitHubPrViewerSession.Loading(normalized))
            loadJob = viewModelScope.launch { loadSession(normalized) }
        }

        fun onToggleExpanded(path: String) {
            val loaded = session as? GitHubPrViewerSession.Loaded ?: return
            val expandedPaths =
                if (path in loaded.expandedPaths) {
                    loaded.expandedPaths - path
                } else {
                    loaded.expandedPaths + path
                }
            publish(loaded.copy(expandedPaths = expandedPaths))
        }

        fun onMerge() {
            val loaded = session as? GitHubPrViewerSession.Loaded ?: return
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
                            else -> fail(loaded.chatId, result.toFailure())
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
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
                            if (session.chatId != chatId) return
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
                    else -> fail(chatId, listed.toFailure())
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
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
                        if (session.chatId != chatId) return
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
                    else -> fail(chatId, detail.toFailure())
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                fail(chatId, GitHubPrViewerFailureUi.DaemonError)
            }
        }

        private fun fail(
            chatId: String,
            reason: GitHubPrViewerFailureUi,
        ) {
            if (session.chatId != chatId) return
            publish(GitHubPrViewerSession.Failed(reason, chatId))
        }

        private fun publish(next: GitHubPrViewerSession) {
            session = next
            _uiState.value = next.toScreenState()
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
        else -> GitHubPrViewerFailureUi.DaemonError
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

    fun toScreenState(): GitHubPrViewerScreenState =
        when (this) {
            is Loading -> GitHubPrViewerScreenState.Loading
            is Empty -> GitHubPrViewerScreenState.Loaded(GitHubPrLoadUi.Empty)
            is Loaded ->
                GitHubPrViewerScreenState.Loaded(
                    GitHubPrLoadUi.Ready(detail.toViewerUi(expandedPaths)),
                )
            is Failed -> GitHubPrViewerScreenState.Failed(reason)
        }
}

sealed interface GitHubPrViewerScreenState {
    data object Loading : GitHubPrViewerScreenState

    data class Loaded(
        val load: GitHubPrLoadUi<GitHubPrViewerContentUi>,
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
