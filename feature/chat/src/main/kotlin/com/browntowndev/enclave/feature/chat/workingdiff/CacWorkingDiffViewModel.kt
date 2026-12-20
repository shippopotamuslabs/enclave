package com.browntowndev.enclave.feature.chat.workingdiff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.cac.FetchChatWorkingDiffUseCase
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffLoadUi
import com.browntowndev.enclave.core.ui.cac.toLoadUi
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Loads the chat's CAC working diff and keeps expand state (ENC-1070). */
@HiltViewModel
class CacWorkingDiffViewModel
    @Inject
    constructor(
        private val fetchChatWorkingDiff: FetchChatWorkingDiffUseCase,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow<CacWorkingDiffScreenState>(CacWorkingDiffScreenState.Loading)
        val uiState: StateFlow<CacWorkingDiffScreenState> = _uiState.asStateFlow()

        private var loaded: CacWorkingDiff? = null
        private var expandedPaths: Set<String> = emptySet()
        private var loadedChatId: String? = null

        fun load(chatId: String?) {
            val normalized = chatId?.trim().orEmpty()
            if (normalized.isEmpty()) {
                loaded = null
                _uiState.value = CacWorkingDiffScreenState.Failed(CacWorkingDiffFailureUi.MissingChat)
                return
            }
            if (normalized == loadedChatId && _uiState.value !is CacWorkingDiffScreenState.Failed) {
                return
            }
            loadedChatId = normalized
            _uiState.value = CacWorkingDiffScreenState.Loading
            viewModelScope.launch {
                when (val result = fetchChatWorkingDiff(normalized)) {
                    is CacWorkingDiffResult.Success -> {
                        loaded = result.value
                        expandedPaths = result.value.files.map { it.path }.toSet()
                        publishReady()
                    }
                    CacWorkingDiffResult.InvalidInput ->
                        fail(CacWorkingDiffFailureUi.MissingChat)
                    CacWorkingDiffResult.NotFound ->
                        fail(CacWorkingDiffFailureUi.UnknownSession)
                    CacWorkingDiffResult.WorkspaceUnavailable ->
                        fail(CacWorkingDiffFailureUi.WorkspaceUnavailable)
                    CacWorkingDiffResult.NoGitBaseline ->
                        fail(CacWorkingDiffFailureUi.NoGitBaseline)
                    is CacWorkingDiffResult.Failure ->
                        fail(CacWorkingDiffFailureUi.DaemonError)
                }
            }
        }

        fun onToggleExpanded(path: String) {
            expandedPaths =
                if (path in expandedPaths) {
                    expandedPaths - path
                } else {
                    expandedPaths + path
                }
            publishReady()
        }

        private fun publishReady() {
            val diff = loaded ?: return
            _uiState.value = CacWorkingDiffScreenState.Loaded(diff.toLoadUi(expandedPaths))
        }

        private fun fail(reason: CacWorkingDiffFailureUi) {
            loaded = null
            _uiState.value = CacWorkingDiffScreenState.Failed(reason)
        }
    }

sealed interface CacWorkingDiffScreenState {
    data object Loading : CacWorkingDiffScreenState

    data class Loaded(
        val load: CacWorkingDiffLoadUi,
    ) : CacWorkingDiffScreenState

    data class Failed(
        val reason: CacWorkingDiffFailureUi,
    ) : CacWorkingDiffScreenState
}

enum class CacWorkingDiffFailureUi {
    MissingChat,
    UnknownSession,
    WorkspaceUnavailable,
    NoGitBaseline,
    DaemonError,
}
