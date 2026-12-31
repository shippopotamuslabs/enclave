package com.browntowndev.enclave.feature.chat.workbench

import com.browntowndev.enclave.core.ui.cac.GITHUB_CONNECT_FAILED_COPY
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.cac.isValidGitHubConnectUrl
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import com.browntowndev.enclave.feature.chat.handleChatFailure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * GitHub repository connection for the workbench setup step (ENC-1377):
 * loading the repository picker, minting connect URLs, and surfacing
 * browser-open failures. The environment list load runs alongside via
 * [loadEnvironmentList] so a failure in either list never clobbers the
 * other.
 */
internal class WorkbenchConnectionCoordinator(
    private val connectionDeps: WorkbenchConnectionDeps,
    private val sharedState: WorkbenchSharedState,
    private val errorHandler: ViewModelErrorHandler,
    private val scope: CoroutineScope,
    private val loadEnvironmentList: () -> Unit,
) {
    fun loadRepositories() {
        if (!sharedState.isLive()) return
        loadEnvironmentList()
        if (!sharedState.beginOperation(WorkbenchOperation.LoadingRepositories)) return
        showRepoPickerLoading()
        scope.launch {
            try {
                applyConnectionResult(connectionDeps.getGitHubConnection())
            } finally {
                sharedState.endOperation(WorkbenchOperation.LoadingRepositories)
            }
        }
    }

    /** Picker Connect action (ENC-814): mint a connect URL and hand it to the caller's browser opener. */
    fun onConnectGitHub(openUrl: (String) -> Unit) {
        scope.launch {
            val result = connectionDeps.getGitHubConnectUrl()
            if (result is GitHubConnectionResult.Success && isValidGitHubConnectUrl(result.value)) {
                openUrl(result.value)
            } else {
                // ENC-1338: a failed fetch must surface like a failed
                // browser open, never drop the tap silently.
                onBrowserOpenFailed(IllegalArgumentException("Invalid GitHub connect URL"))
            }
        }
    }

    fun onBrowserOpenFailed(error: Exception) {
        errorHandler.handleChatFailure(
            operationName = WORKBENCH_GITHUB_CONNECT_OPERATION,
            userMessage = GITHUB_CONNECT_FAILED_COPY,
            cause = error,
            devMessage = "Workbench GitHub browser open failed (${error.javaClass.simpleName})",
        )
        sharedState._uiState.update { state ->
            val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
            // ENC-1338: Empty (connected, zero repositories) surfaces the
            // failure as Failed; it must not read as Disconnected, and
            // Ready/Hidden/Loading stay untouched.
            val next =
                when (setup.repoPicker) {
                    is GitHubRepoPickerUiState.Disconnected -> GitHubRepoPickerUiState.Disconnected(GITHUB_CONNECT_FAILED_COPY)
                    GitHubRepoPickerUiState.Empty -> GitHubRepoPickerUiState.Failed(GITHUB_CONNECT_FAILED_COPY)
                    else -> return@update state
                }
            state.copy(step = setup.copy(repoPicker = next))
        }
    }

    private fun showRepoPickerLoading() {
        sharedState._uiState.update { state ->
            val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
            state.copy(step = setup.copy(repoPicker = GitHubRepoPickerUiState.Loading))
        }
    }

    private fun applyConnectionResult(result: GitHubConnectionResult<GitHubConnectionState>) {
        when (result) {
            is GitHubConnectionResult.Success -> applyConnectionState(result.value)
            is GitHubConnectionResult.Failure -> applyConnectionFailure()
        }
    }

    private fun applyConnectionState(connection: GitHubConnectionState) {
        sharedState._uiState.update { state ->
            val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
            state.copy(step = setupStepForConnection(setup, connection))
        }
    }

    private fun setupStepForConnection(
        setup: WorkbenchStepUi.Setup,
        connection: GitHubConnectionState,
    ): WorkbenchStepUi.Setup =
        when (connection) {
            GitHubConnectionState.Disconnected ->
                setup.copy(
                    repoPicker = GitHubRepoPickerUiState.Disconnected(),
                    selectedRepository = null,
                )
            is GitHubConnectionState.Connected ->
                setup.copy(
                    repoPicker =
                        if (connection.repositories.isEmpty()) {
                            GitHubRepoPickerUiState.Empty
                        } else {
                            GitHubRepoPickerUiState.Ready(connection.repositories)
                        },
                    selectedRepository =
                        setup.selectedRepository?.takeIf { it in connection.repositories },
                )
        }

    private fun applyConnectionFailure() {
        sharedState._uiState.update { state ->
            val setup = state.step as? WorkbenchStepUi.Setup ?: return@update state
            state.copy(
                step =
                    setup.copy(
                        repoPicker = GitHubRepoPickerUiState.Failed(),
                        selectedRepository = null,
                    ),
            )
        }
    }
}
