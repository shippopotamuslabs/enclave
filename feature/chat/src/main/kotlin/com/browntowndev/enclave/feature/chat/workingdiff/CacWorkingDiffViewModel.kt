package com.browntowndev.enclave.feature.chat.workingdiff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.cac.FetchChatWorkingDiffUseCase
import com.browntowndev.enclave.application.usecase.cac.GetChatCacEnvironmentUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.core.ui.cac.CacWorkingDiffLoadUi
import com.browntowndev.enclave.core.ui.cac.reportCacFailure
import com.browntowndev.enclave.core.ui.cac.toLoadUi
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.handleChatExceptionalFailure
import com.browntowndev.enclave.feature.chat.toUi
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal const val WORKING_DIFF_LOAD_OPERATION = "chat.workingdiff.load"

/** Loads the chat's CAC working diff and keeps expand state (ENC-1070). */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CacWorkingDiffViewModel
    @Inject
    constructor(
        private val fetchChatWorkingDiff: FetchChatWorkingDiffUseCase,
        private val observeEntitlementState: ObserveEntitlementStateUseCase,
        private val errorHandler: ViewModelErrorHandler,
        private val getChatCacEnvironment: GetChatCacEnvironmentUseCase,
    ) : ViewModel() {
        private val session = MutableStateFlow<WorkingDiffSession>(WorkingDiffSession.Loading())
        private val screenState = MutableStateFlow<CacWorkingDiffScreenState>(CacWorkingDiffScreenState.Loading)
        private val environmentFlow =
            session.flatMapLatest { current ->
                current.chatId?.takeIf { it.isNotBlank() }?.let { getChatCacEnvironment(it) } ?: flowOf(null)
            }
        val uiState: StateFlow<CacWorkingDiffUiState> =
            combine(screenState, observeEntitlementState(), environmentFlow) { screen, entitlement, environment ->
                CacWorkingDiffUiState(
                    access = entitlement.toCacAccess().toUi(),
                    signedOut = entitlement == EntitlementState.SignedOut,
                    screen = screen,
                    environment = environment,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = CacWorkingDiffUiState(),
            )

        private var loadJob: Job? = null

        fun load(chatId: String?) {
            val normalized = chatId?.trim().orEmpty()
            if (normalized.isEmpty()) {
                loadJob?.cancel()
                publish(WorkingDiffSession.Failed(CacWorkingDiffFailureUi.MissingChat))
                return
            }
            val current = session.value
            if (normalized == current.chatId && current !is WorkingDiffSession.Failed) {
                return
            }
            loadJob?.cancel()
            publish(WorkingDiffSession.Loading(normalized))
            loadJob =
                viewModelScope.launch {
                    try {
                        when (val result = fetchChatWorkingDiff(normalized)) {
                            is CacWorkingDiffResult.Success -> publishLoaded(normalized, result.value)
                            CacWorkingDiffResult.InvalidInput ->
                                fail(normalized, CacWorkingDiffFailureUi.MissingChat)
                            CacWorkingDiffResult.NotFound ->
                                fail(normalized, CacWorkingDiffFailureUi.UnknownSession)
                            CacWorkingDiffResult.WorkspaceUnavailable ->
                                fail(normalized, CacWorkingDiffFailureUi.WorkspaceUnavailable)
                            CacWorkingDiffResult.NoGitBaseline ->
                                fail(normalized, CacWorkingDiffFailureUi.NoGitBaseline)
                            is CacWorkingDiffResult.Failure -> {
                                reportFailure(normalized, result)
                                fail(normalized, CacWorkingDiffFailureUi.DaemonError)
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        if (session.value.chatId == normalized) {
                            errorHandler.handleChatExceptionalFailure(
                                operationName = WORKING_DIFF_LOAD_OPERATION,
                                cause = error,
                                devMessage = "CAC working diff load failed unexpectedly",
                            )
                        }
                        fail(normalized, CacWorkingDiffFailureUi.DaemonError)
                    }
                }
        }

        fun onToggleExpanded(path: String) {
            session.update { current ->
                val loaded = current as? WorkingDiffSession.Loaded ?: return@update current
                val expandedPaths =
                    if (path in loaded.expandedPaths) {
                        loaded.expandedPaths - path
                    } else {
                        loaded.expandedPaths + path
                    }
                loaded.copy(expandedPaths = expandedPaths)
            }
            screenState.value = session.value.toScreenState()
        }

        private fun publishLoaded(
            chatId: String,
            diff: CacWorkingDiff,
        ) {
            if (session.value.chatId != chatId) return
            publish(
                WorkingDiffSession.Loaded(
                    chatId = chatId,
                    diff = diff,
                    expandedPaths = emptySet(),
                ),
            )
        }

        /**
         * ENC-1090: a typed daemon/transport failure records one exceptional
         * failure for the current chat only (stale results stay silent, like
         * [fail]). UI state is unchanged by reporting.
         */
        private fun reportFailure(
            chatId: String,
            failure: CacWorkingDiffResult.Failure,
        ) {
            if (session.value.chatId != chatId) return
            errorHandler.reportCacFailure(
                WORKING_DIFF_LOAD_OPERATION,
                "CAC working diff load failed",
                failure.diagnostic,
                failure.errorType,
            )
        }

        private fun fail(
            chatId: String,
            reason: CacWorkingDiffFailureUi,
        ) {
            if (session.value.chatId != chatId) return
            publish(WorkingDiffSession.Failed(reason, chatId))
        }

        private fun publish(next: WorkingDiffSession) {
            session.value = next
            screenState.value = next.toScreenState()
        }
    }

/** Presentation state for the working-diff route, including CAC access. */
data class CacWorkingDiffUiState(
    val access: CacAccessUi = CacAccessUi.Hidden,
    val signedOut: Boolean = false,
    val screen: CacWorkingDiffScreenState = CacWorkingDiffScreenState.Loading,
    /** CAC environment bound to the chat, for the header line (ENC-1427); null until bound. */
    val environment: String? = null,
)

private sealed interface WorkingDiffSession {
    val chatId: String?

    data class Loading(
        override val chatId: String? = null,
    ) : WorkingDiffSession

    data class Loaded(
        override val chatId: String,
        val diff: CacWorkingDiff,
        val expandedPaths: Set<String>,
    ) : WorkingDiffSession

    data class Failed(
        val reason: CacWorkingDiffFailureUi,
        override val chatId: String? = null,
    ) : WorkingDiffSession

    fun toScreenState(): CacWorkingDiffScreenState =
        when (this) {
            is Loading -> CacWorkingDiffScreenState.Loading
            is Loaded -> CacWorkingDiffScreenState.Loaded(diff.toLoadUi(expandedPaths))
            is Failed -> CacWorkingDiffScreenState.Failed(reason)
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
