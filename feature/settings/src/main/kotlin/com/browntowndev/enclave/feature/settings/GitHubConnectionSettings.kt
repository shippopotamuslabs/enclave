package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.cac.DisconnectGitHubUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Deep link to the GitHub App installations page (ENC-1024). */
internal const val GITHUB_INSTALLATIONS_URL = "https://github.com/settings/installations"

internal const val GITHUB_LOAD_FAILED_COPY = "Could not load your GitHub connection. Try again."
internal const val GITHUB_CONNECT_FAILED_COPY = "Could not open GitHub sign-in. Try again."
internal const val GITHUB_DISCONNECT_FAILED_COPY =
    "Disconnect failed. Your connection is still active. Try again."

/** Presentation state for the signed-in-only GitHub section (ENC-1024). Carries no tokens or ids. */
@Immutable
sealed interface GitHubSectionUiState {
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
        val repositoryCount: Int,
        val message: String? = null,
        val isBusy: Boolean = false,
    ) : GitHubSectionUiState
}

/** Signed-in gating (ENC-1017 local-only mode): the section renders only for an authenticated user. */
internal fun gitHubSectionVisible(auth: AuthStateUi): Boolean = auth is AuthStateUi.Authenticated

@HiltViewModel
class GitHubConnectionViewModel
    @Inject
    constructor(
        private val getGitHubConnection: GetGitHubConnectionUseCase,
        private val getGitHubConnectUrl: GetGitHubConnectUrlUseCase,
        private val disconnectGitHub: DisconnectGitHubUseCase,
    ) : ViewModel() {
        private val mutableUiState = MutableStateFlow<GitHubSectionUiState>(GitHubSectionUiState.Loading)
        val uiState: StateFlow<GitHubSectionUiState> = mutableUiState.asStateFlow()

        private var refreshJob: Job? = null

        init {
            refresh()
        }

        /** Loads the connection state. A refresh already in flight is not restarted. */
        fun refresh() {
            if (refreshJob?.isActive == true) return
            mutableUiState.value = GitHubSectionUiState.Loading
            refreshJob =
                viewModelScope.launch {
                    mutableUiState.value =
                        when (val result = getGitHubConnection()) {
                            is GitHubConnectionResult.Success -> result.value.toUiState()
                            is GitHubConnectionResult.Failure -> GitHubSectionUiState.Failed(GITHUB_LOAD_FAILED_COPY)
                        }
                }
        }

        /**
         * Fetches a fresh connect URL on every tap (the CAC state is single-use per POST, so
         * the URL is never cached across attempts) and hands it to [openUrl] for the browser.
         */
        fun onConnectClick(openUrl: (String) -> Unit) {
            viewModelScope.launch {
                val result = getGitHubConnectUrl()
                val url = (result as? GitHubConnectionResult.Success)?.value
                if (url.isNullOrBlank()) {
                    mutableUiState.update { current ->
                        when (current) {
                            is GitHubSectionUiState.Connected -> current.copy(message = GITHUB_CONNECT_FAILED_COPY)
                            else -> GitHubSectionUiState.Disconnected(GITHUB_CONNECT_FAILED_COPY)
                        }
                    }
                } else {
                    openUrl(url)
                }
            }
        }

        fun onDisconnectClick() {
            val current = uiState.value as? GitHubSectionUiState.Connected ?: return
            if (current.isBusy) return
            mutableUiState.value = current.copy(isBusy = true, message = null)
            viewModelScope.launch {
                mutableUiState.value =
                    when (disconnectGitHub()) {
                        is GitHubConnectionResult.Success -> GitHubSectionUiState.Disconnected()
                        is GitHubConnectionResult.Failure ->
                            current.copy(isBusy = false, message = GITHUB_DISCONNECT_FAILED_COPY)
                    }
            }
        }

        private fun GitHubConnectionState.toUiState(): GitHubSectionUiState =
            when (this) {
                is GitHubConnectionState.Disconnected -> GitHubSectionUiState.Disconnected()
                is GitHubConnectionState.Connected ->
                    GitHubSectionUiState.Connected(
                        accountLogin = accountLogin,
                        repositoryCount = repositories.size,
                    )
            }
    }

@Composable
internal fun GitHubConnectionSection(
    state: GitHubSectionUiState,
    onConnectClick: () -> Unit,
    onDisconnectClick: () -> Unit,
    onRetryClick: () -> Unit,
    onOpenInstallationsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state is GitHubSectionUiState.Hidden) return
    Column(modifier = modifier.fillMaxWidth()) {
        EnclaveSectionHeader(text = "GitHub")
        EnclavePanel {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (state) {
                    GitHubSectionUiState.Hidden -> Unit
                    GitHubSectionUiState.Loading ->
                        Text(text = "Loading your GitHub connection...")
                    is GitHubSectionUiState.Failed -> {
                        Text(text = state.message)
                        EnclaveTextButton(text = "Retry", onClick = onRetryClick)
                    }
                    is GitHubSectionUiState.Disconnected -> {
                        Text(text = "Connect your GitHub account.")
                        state.message?.let { message ->
                            Text(
                                text = message,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                        EnclaveTextButton(text = "Connect", onClick = onConnectClick)
                    }
                    is GitHubSectionUiState.Connected -> {
                        Text(text = "GitHub: connected as ${state.accountLogin}")
                        Text(
                            text = if (state.repositoryCount == 1) "1 repository" else "${state.repositoryCount} repositories",
                            color = EnclaveThemeAccessor.colors.textMuted,
                        )
                        state.message?.let { message ->
                            Text(
                                text = message,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                        Text(
                            text = "Uninstall the GitHub App on GitHub to remove its access.",
                            color = EnclaveThemeAccessor.colors.textMuted,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            EnclaveTextButton(
                                text = "Reconnect",
                                onClick = onConnectClick,
                                enabled = !state.isBusy,
                            )
                            EnclaveTextButton(
                                text = "Disconnect",
                                onClick = onDisconnectClick,
                                enabled = !state.isBusy,
                            )
                            EnclaveTextButton(text = "Manage app on GitHub", onClick = onOpenInstallationsClick)
                        }
                    }
                }
            }
        }
    }
}
