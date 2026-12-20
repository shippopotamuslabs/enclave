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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
        private val session = MutableStateFlow<GitHubPrViewerSession>(GitHubPrViewerSession.Loading())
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
            val current = session.value
            if (normalized == current.chatId && current !is GitHubPrViewerSession.Failed) {
                return
            }
            loadJob?.cancel()
            publish(GitHubPrViewerSession.Loading(normalized))
            loadJob = viewModelScope.launch { loadSession(normalized) }
        }

        fun onToggleExpanded(path: String) {
            session.update { current ->
                val loaded = current as? GitHubPrViewerSession.Loaded ?: return@update current
                val expandedPaths =
                    if (path in loaded.expandedPaths) {
                        loaded.expandedPaths - path
                    } else {
                        loaded.expandedPaths + path
                    }
                loaded.copy(expandedPaths = expandedPaths)
            }
            _uiState.value = session.value.toScreenState()
        }

        fun onMerge() {
            val loaded = session.value as? GitHubPrViewerSession.Loaded ?: return
            val detail = loaded.detail ?: return
            if (!detail.pullRequest.canMerge()) {
                return
            }
            loadJob?.cancel()
            loadJob =
                viewModelScope.launch {
                    when (val result = mergeChatPullRequest(loaded.chatId, detail.pullRequest.ref.number)) {
                        is GitHubPrResult.Success, is GitHubPrResult.MergeBlocked ->
                            loadDetail(loaded.chatId, detail.pullRequest.ref.number, loaded.expandedPaths)
                        else -> fail(loaded.chatId, result.toFailure())
                    }
                }
        }

        private suspend fun loadSession(chatId: String) {
            when (val listed = fetchChatPullRequests(chatId)) {
                is GitHubPrResult.Success -> {
                    val selected = listed.value.preferredPullRequest()
                    if (selected == null) {
                        publish(GitHubPrViewerSession.Empty(chatId))
                    } else {
                        loadDetail(chatId, selected.ref.number, emptySet())
                    }
                }
                else -> fail(chatId, listed.toFailure())
            }
        }

        private suspend fun loadDetail(
            chatId: String,
            number: Int,
            expandedPaths: Set<String>,
        ) {
            when (val detail = fetchChatPullRequestDetail(chatId, number)) {
                is GitHubPrResult.Success -> {
                    if (session.value.chatId != chatId) return
                    val expanded =
                        expandedPaths.ifEmpty { detail.value.diffs.map { it.path }.toSet() }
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
        is GitHubPrResult.MergeBlocked, is GitHubPrResult.Failure, is GitHubPrResult.Success ->
            GitHubPrViewerFailureUi.DaemonError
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
        val detail: GitHubSessionPullRequestDetail?,
        val expandedPaths: Set<String>,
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
                    detail
                        ?.let { GitHubPrLoadUi.Ready(it.toViewerUi(expandedPaths)) }
                        ?: GitHubPrLoadUi.Empty,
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
