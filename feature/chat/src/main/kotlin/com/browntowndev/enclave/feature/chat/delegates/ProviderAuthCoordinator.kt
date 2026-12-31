package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.inference.AuthProvider
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.application.usecase.inference.ObserveProviderAuthPromptUseCase
import com.browntowndev.enclave.application.usecase.inference.ResolveProviderAuthPromptUseCase
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.ui.cac.GITHUB_CONNECT_FAILED_COPY
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCardUiState
import com.browntowndev.enclave.core.ui.cac.isValidGitHubConnectUrl
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import com.browntowndev.enclave.feature.chat.handleChatFailure
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Shared fetch-and-validate helper for GitHub connect URLs used by chat delegates (ENC-1024). */
internal suspend fun GetGitHubConnectUrlUseCase.fetchValidGitHubConnectUrl(): String? {
    val url = (this() as? GitHubConnectionResult.Success)?.value ?: return null
    return url.takeIf(::isValidGitHubConnectUrl)
}

/**
 * Owns the in-chat provider sign-in card lifecycle (ENC-1024): observing pending
 * requests, polling GitHub connection state, launching validated OAuth connect URLs,
 * and resolving the suspended prompt only after explicit user confirmation.
 */
// ENC-943 (TooManyFunctions, 16 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
class ProviderAuthCoordinator
    @Inject
    constructor(
        private val getGitHubConnectionUseCase: GetGitHubConnectionUseCase,
        private val getGitHubConnectUrlUseCase: GetGitHubConnectUrlUseCase,
        private val observeProviderAuthPromptUseCase: ObserveProviderAuthPromptUseCase,
        private val resolveProviderAuthPromptUseCase: ResolveProviderAuthPromptUseCase,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        private val _cardState = MutableStateFlow<ProviderAuthCardUiState?>(null)
        val cardState: StateFlow<ProviderAuthCardUiState?> = _cardState.asStateFlow()

        private var started = false
        private var authCheckJob: Job? = null
        private var connectJob: Job? = null

        fun start(scope: CoroutineScope) {
            if (started) return
            started = true
            observeProviderAuthPromptUseCase()
                .onEach { request ->
                    if (request == null || request.provider != AuthProvider.GITHUB) {
                        cancelInFlight()
                        _cardState.value = null
                    } else if (_cardState.value?.requestId != request.requestId) {
                        cancelInFlight()
                        _cardState.value = ProviderAuthCardUiState.Waiting(request.requestId)
                        checkConnection(scope, request.requestId)
                    }
                }.launchIn(scope)
        }

        fun onConnectClick(
            scope: CoroutineScope,
            openUrl: (String) -> Unit,
        ) {
            val requestId = _cardState.value?.requestId ?: return
            authCheckJob?.cancel()
            connectJob?.cancel()
            connectJob =
                scope.launch {
                    val url = getGitHubConnectUrlUseCase.fetchValidGitHubConnectUrl()
                    if (_cardState.value?.requestId != requestId) return@launch
                    if (url != null) {
                        _cardState.value = ProviderAuthCardUiState.Waiting(requestId, isBrowserOpen = true)
                        openUrl(url)
                    } else {
                        onBrowserOpenFailed(IllegalArgumentException("Invalid GitHub connect URL"))
                    }
                }
        }

        fun onBrowserOpenFailed(error: Exception) {
            val requestId = _cardState.value?.requestId ?: return
            DebugLog.d(TAG, "Provider auth browser open failed (" + error.javaClass.simpleName + ")")
            errorHandler.handleChatFailure(
                operationName = "chat.providerauth.browser.open",
                userMessage = GITHUB_CONNECT_FAILED_COPY,
                cause = error,
                devMessage = "Provider auth browser open failed (${error.javaClass.simpleName})",
            )
            _cardState.value = ProviderAuthCardUiState.Failed(requestId)
        }

        fun onResume(scope: CoroutineScope) {
            val card = _cardState.value ?: return
            if (card is ProviderAuthCardUiState.Waiting && card.isBrowserOpen) {
                checkConnection(scope, card.requestId)
            }
        }

        fun onRetry(scope: CoroutineScope) {
            val requestId = _cardState.value?.requestId ?: return
            _cardState.value = ProviderAuthCardUiState.Waiting(requestId)
            checkConnection(scope, requestId)
        }

        fun onContinue() {
            val requestId = _cardState.value?.requestId ?: return
            cancelInFlight()
            _cardState.value = null
            resolveProviderAuthPromptUseCase(requestId = requestId, connected = true)
        }

        fun onCancel() {
            val requestId = _cardState.value?.requestId ?: return
            cancelInFlight()
            _cardState.value = null
            resolveProviderAuthPromptUseCase(requestId = requestId, connected = false)
        }

        fun onDismiss() {
            if (_cardState.value is ProviderAuthCardUiState.Connected) {
                onContinue()
            } else {
                onCancel()
            }
        }

        private fun cancelInFlight() {
            authCheckJob?.cancel()
            authCheckJob = null
            connectJob?.cancel()
            connectJob = null
        }

        private fun checkConnection(
            scope: CoroutineScope,
            requestId: String,
        ) {
            authCheckJob?.cancel()
            authCheckJob =
                scope.launch {
                    val result = fetchConnectionOrNull(requestId) ?: return@launch
                    if (_cardState.value?.requestId != requestId) return@launch
                    applyConnectionResult(result, requestId)
                }
        }

        private suspend fun fetchConnectionOrNull(
            requestId: String,
        ): GitHubConnectionResult<GitHubConnectionState>? =
            try {
                getGitHubConnectionUseCase()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DebugLog.d(TAG, "Provider auth check failed (" + error.javaClass.simpleName + ")")
                if (_cardState.value?.requestId == requestId) {
                    _cardState.value = ProviderAuthCardUiState.Failed(requestId)
                }
                null
            }

        private fun applyConnectionResult(
            result: GitHubConnectionResult<GitHubConnectionState>,
            requestId: String,
        ) {
            when (result) {
                is GitHubConnectionResult.Failure -> applyConnectionFailure(result, requestId)
                is GitHubConnectionResult.Success -> applyConnectionState(result.value, requestId)
            }
        }

        private fun applyConnectionFailure(
            result: GitHubConnectionResult.Failure,
            requestId: String,
        ) {
            if (result.diagnostic == CacConnectionDiagnostic.NOT_CONFIGURED) {
                _cardState.value = null
                resolveProviderAuthPromptUseCase(requestId = requestId, connected = false)
            } else {
                _cardState.value = ProviderAuthCardUiState.Failed(requestId)
            }
        }

        private fun applyConnectionState(
            state: GitHubConnectionState,
            requestId: String,
        ) {
            when (state) {
                is GitHubConnectionState.Connected -> applyConnected(state, requestId)
                is GitHubConnectionState.Disconnected -> applyDisconnected(requestId)
            }
        }

        private fun applyConnected(
            state: GitHubConnectionState.Connected,
            requestId: String,
        ) {
            // Keep Connected visible until the user confirms via Continue/Dismiss.
            _cardState.value =
                ProviderAuthCardUiState.Connected(
                    requestId = requestId,
                    accountLogin = state.accountLogin,
                    repositoryCount = state.repositories.size,
                )
        }

        private fun applyDisconnected(requestId: String) {
            _cardState.update { current ->
                val keepBrowserOpen =
                    current is ProviderAuthCardUiState.Waiting &&
                        current.requestId == requestId &&
                        current.isBrowserOpen
                ProviderAuthCardUiState.Waiting(requestId, isBrowserOpen = keepBrowserOpen)
            }
        }

        private companion object {
            const val TAG = "ProviderAuthCoordinator"
        }
    }
