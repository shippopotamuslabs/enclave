package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.usecase.auth.GetAuthStateUseCase
import com.browntowndev.enclave.application.usecase.cac.DisconnectGitHubUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.URI
import javax.inject.Inject

internal const val GITHUB_LOAD_FAILED_COPY = "Could not load your GitHub connection. Try again."
internal const val GITHUB_CONNECT_FAILED_COPY = "Could not open GitHub sign-in. Try again."
internal const val GITHUB_DISCONNECT_FAILED_COPY = "Disconnect failed. Your connection is still active. Try again."

/** Presentation state for the signed-in-only GitHub section (ENC-1024). Carries no tokens or ids. */
@Immutable
sealed interface GitHubSectionUiState {
    /** Local-only (ENC-1017): GitHub surfaces stay absent. */
    data object Hidden : GitHubSectionUiState

    data object Loading : GitHubSectionUiState

    data class Failed(val message: String) : GitHubSectionUiState

    data class Disconnected(val message: String? = null) : GitHubSectionUiState

    data class Connected(val accountLogin: String, val repositoryCount: Int, val message: String? = null, val isBusy: Boolean = false,
        val repositories: List<String> = emptyList()) : GitHubSectionUiState
}

/** Signed-in gating (ENC-1017 local-only mode): the section renders only for an authenticated user. */
internal fun gitHubSectionVisible(auth: AuthStateUi): Boolean = auth is AuthStateUi.Authenticated

/** Accepts only https URLs on github.com; the server-supplied URL never reaches the browser unchecked. */
internal fun isValidGitHubConnectUrl(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    val host = uri.host ?: return false
    return uri.scheme == "https" && (host == "github.com" || host.endsWith(".github.com"))
}

@HiltViewModel
class GitHubConnectionViewModel
    @Inject
    constructor(
        private val getGitHubConnection: GetGitHubConnectionUseCase,
        private val getGitHubConnectUrl: GetGitHubConnectUrlUseCase,
        private val disconnectGitHub: DisconnectGitHubUseCase,
        private val getAuthState: GetAuthStateUseCase,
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
                    val url = (getGitHubConnectUrl() as? GitHubConnectionResult.Success)?.value
                    if (url != null && isValidGitHubConnectUrl(url)) {
                        openUrl(url)
                    } else {
                        onBrowserOpenFailed(IllegalArgumentException("Invalid GitHub connect URL"))
                    }
                } finally {
                    operationInFlight = false
                }
            }
        }

        fun onBrowserOpenFailed(error: Exception) {
            lastOpenError = error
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
                    when (disconnectGitHub()) {
                        is GitHubConnectionResult.Success -> mutableUiState.value = GitHubSectionUiState.Disconnected()
                        is GitHubConnectionResult.Failure ->
                            mutableUiState.update { latest ->
                                if (latest is GitHubSectionUiState.Connected && latest.accountLogin == current.accountLogin) {
                                    latest.copy(isBusy = false, message = GITHUB_DISCONNECT_FAILED_COPY)
                                } else {
                                    latest
                                }
                            }
                    }
                } finally {
                    operationInFlight = false
                }
            }
        }

        private fun GitHubConnectionState.toUiState(): GitHubSectionUiState =
            when (this) {
                is GitHubConnectionState.Disconnected -> GitHubSectionUiState.Disconnected()
                is GitHubConnectionState.Connected ->
                    GitHubSectionUiState.Connected(accountLogin, repositories.size, repositories = repositories)
            }
    }
