package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.usecase.auth.GetAuthStateUseCase
import com.browntowndev.enclave.application.usecase.cac.DisconnectGitHubUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.core.ui.cac.GITHUB_CONNECT_FAILED_COPY
import com.browntowndev.enclave.core.ui.cac.isValidGitHubConnectUrl
import com.browntowndev.enclave.core.ui.cac.reportCacFailure
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal const val GITHUB_LOAD_FAILED_COPY = "Could not load your GitHub connection. Try again."
internal const val GITHUB_DISCONNECT_FAILED_COPY = "Disconnect failed. Your connection is still active. Try again."
internal const val GITHUB_CONNECTION_LOAD_OPERATION = "settings.github.connection.load"
internal const val GITHUB_CONNECTION_CONNECT_OPERATION = "settings.github.connection.connect"
internal const val GITHUB_CONNECTION_DISCONNECT_OPERATION = "settings.github.connection.disconnect"

/** Presentation state for the signed-in-only GitHub section (ENC-1024). Carries no tokens or ids. */
@Immutable
sealed interface GitHubSectionUiState {
    /** Local-only (ENC-1017): GitHub surfaces stay absent. */
    data object Hidden : GitHubSectionUiState

    data object Loading : GitHubSectionUiState

    data class Failed(
        val message: String,
    ) : GitHubSectionUiState

    data class Disconnected(
        val message: String? = null,
    ) : GitHubSectionUiState

    data class Connected(
        val accountLogin: String,
        val repositories: List<String> = emptyList(),
        val message: String? = null,
        val isBusy: Boolean = false,
    ) : GitHubSectionUiState
}

/** Grouped GitHub section actions (ENC-1024): one holder instead of threading four callbacks. */
@Immutable
data class GitHubSectionActions(
    val onConnect: () -> Unit = {},
    val onDisconnect: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpenInstallations: () -> Unit = {},
)

/** Signed-in gating (ENC-1017 local-only mode): the section renders only for an authenticated user. */
internal fun gitHubSectionVisible(auth: AuthStateUi): Boolean = auth is AuthStateUi.Authenticated

@HiltViewModel
class GitHubConnectionViewModel
    @Inject
    constructor(
        private val getGitHubConnection: GetGitHubConnectionUseCase,
        private val getGitHubConnectUrl: GetGitHubConnectUrlUseCase,
        private val disconnectGitHub: DisconnectGitHubUseCase,
        private val getAuthState: GetAuthStateUseCase,
        private val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        private val mutableUiState = MutableStateFlow<GitHubSectionUiState>(GitHubSectionUiState.Loading)
        val uiState: StateFlow<GitHubSectionUiState> = mutableUiState.asStateFlow()

        // Serializes refresh/connect/disconnect; set synchronously on tap for any dispatcher.
        private var lastOpenError: Exception? = null
        private var operationInFlight = false

        fun refresh() {
            if (operationInFlight) return
            if (getAuthState().value !is AuthState.Authenticated) {
                mutableUiState.value = GitHubSectionUiState.Hidden
                return
            }
            operationInFlight = true
            viewModelScope.launch {
                try {
                    mutableUiState.value = GitHubSectionUiState.Loading
                    mutableUiState.value =
                        when (val result = getGitHubConnection()) {
                            is GitHubConnectionResult.Success -> result.value.toUiState()
                            is GitHubConnectionResult.Failure ->
                                if (result.diagnostic == CacConnectionDiagnostic.NOT_CONFIGURED) {
                                    GitHubSectionUiState.Hidden
                                } else {
                                    reportLoadFailure(result)
                                    GitHubSectionUiState.Failed(GITHUB_LOAD_FAILED_COPY)
                                }
                        }
                } finally {
                    operationInFlight = false
                }
            }
        }

        /** Fresh URL per tap (CAC state is single-use per POST, never cached); validated before [openUrl]. */
        fun onConnectClick(openUrl: (String) -> Unit) {
            if (operationInFlight) return
            operationInFlight = true
            viewModelScope.launch {
                try {
                    when (val result = getGitHubConnectUrl()) {
                        is GitHubConnectionResult.Success ->
                            if (isValidGitHubConnectUrl(result.value)) {
                                openUrl(result.value)
                            } else {
                                onBrowserOpenFailed(IllegalArgumentException("Invalid GitHub connect URL"))
                            }
                        is GitHubConnectionResult.Failure -> {
                            // ENC-1185: unavailable connect URL records one
                            // EXPECTED outcome carrying the bounded diagnostic
                            // and error type; the invalid-URL path above
                            // records through onBrowserOpenFailed instead.
                            reportExpectedCacFailure(
                                operationName = GITHUB_CONNECTION_CONNECT_OPERATION,
                                label = "GitHub connect failed",
                                userMessage = GITHUB_CONNECT_FAILED_COPY,
                                failure = result,
                            )
                            lastOpenError = IllegalStateException("Invalid GitHub connect URL")
                            showConnectFailedState()
                        }
                    }
                } finally {
                    operationInFlight = false
                }
            }
        }

        fun onBrowserOpenFailed(error: Exception) {
            lastOpenError = error
            // ENC-1185: invalid URLs funnel here from onConnectClick and
            // real browser-open failures arrive from the UI; each call
            // records exactly one EXPECTED outcome.
            errorHandler.handleSettingsFailure(
                operationName = GITHUB_CONNECTION_CONNECT_OPERATION,
                userMessage = GITHUB_CONNECT_FAILED_COPY,
                cause = error,
                devMessage = "GitHub connect browser open failed",
            )
            showConnectFailedState()
        }

        private fun showConnectFailedState() {
            mutableUiState.update { current ->
                when (current) {
                    is GitHubSectionUiState.Connected -> current.copy(message = GITHUB_CONNECT_FAILED_COPY)
                    else -> GitHubSectionUiState.Disconnected(GITHUB_CONNECT_FAILED_COPY)
                }
            }
        }

        fun onDisconnectClick() {
            if (operationInFlight) return
            val current = uiState.value as? GitHubSectionUiState.Connected ?: return
            mutableUiState.value = current.copy(isBusy = true, message = null)
            operationInFlight = true
            viewModelScope.launch {
                try {
                    when (val result = disconnectGitHub()) {
                        is GitHubConnectionResult.Success -> mutableUiState.value = GitHubSectionUiState.Disconnected()
                        is GitHubConnectionResult.Failure -> {
                            reportExpectedCacFailure(
                                operationName = GITHUB_CONNECTION_DISCONNECT_OPERATION,
                                label = "GitHub disconnect failed",
                                userMessage = GITHUB_DISCONNECT_FAILED_COPY,
                                failure = result,
                            )
                            mutableUiState.update { latest ->
                                if (latest is GitHubSectionUiState.Connected && latest.accountLogin == current.accountLogin) {
                                    latest.copy(isBusy = false, message = GITHUB_DISCONNECT_FAILED_COPY)
                                } else {
                                    latest
                                }
                            }
                        }
                    }
                } finally {
                    operationInFlight = false
                }
            }
        }

        /**
         * ENC-1090: a failed load records one exceptional failure at this
         * boundary (crash sink plus operation outcome via the handler);
         * the diagnostic and bounded error type ride the dev message and
         * cause — never a raw HTTP code, token or response body. UI state
         * is unchanged.
         */
        /**
         * ENC-1185: one EXPECTED outcome for a typed CAC connect/disconnect
         * failure; the diagnostic and bounded error type ride the dev
         * message — never a raw HTTP code, token or response body. Mirrors
         * [reportLoadFailure]'s bounded shape at EXPECTED classification.
         */
        private fun reportExpectedCacFailure(
            operationName: String,
            label: String,
            userMessage: String,
            failure: GitHubConnectionResult.Failure,
        ) {
            val devMessage = "$label: diagnostic=${failure.diagnostic} errorType=${failure.errorType}"
            errorHandler.handleSettingsFailure(
                operationName = operationName,
                userMessage = userMessage,
                cause = IllegalStateException(devMessage),
                devMessage = devMessage,
                errorTypeForCause = { failure.errorType },
            )
        }

        private fun reportLoadFailure(failure: GitHubConnectionResult.Failure) {
            errorHandler.reportCacFailure(
                GITHUB_CONNECTION_LOAD_OPERATION,
                "GitHub connection load failed",
                failure.diagnostic,
                failure.errorType,
            )
        }

        private fun GitHubConnectionState.toUiState(): GitHubSectionUiState =
            when (this) {
                is GitHubConnectionState.Disconnected -> GitHubSectionUiState.Disconnected()
                is GitHubConnectionState.Connected ->
                    GitHubSectionUiState.Connected(accountLogin, repositories)
            }
    }
