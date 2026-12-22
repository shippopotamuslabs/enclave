package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerCopy
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.cac.repoPickerAllowsSubmit
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPicker as SharedGitHubRepoPicker

private val settingsRepoPickerCopy =
    GitHubRepoPickerCopy(
        loading = "Loading your repositories...",
        failed = GITHUB_LOAD_FAILED_COPY,
        connectPrompt = "Connect GitHub to choose a repository.",
        connectAction = "Connect GitHub",
        empty = "No repositories found. Add one on GitHub, then try again.",
        manageApp = "Manage app on GitHub",
        retry = "Retry",
        choosePrompt = "Choose a repository to continue.",
    )

internal fun GitHubSectionUiState.toRepoPickerUiState(): GitHubRepoPickerUiState =
    when (this) {
        GitHubSectionUiState.Hidden -> GitHubRepoPickerUiState.Hidden
        GitHubSectionUiState.Loading -> GitHubRepoPickerUiState.Loading
        is GitHubSectionUiState.Failed -> GitHubRepoPickerUiState.Failed(message)
        is GitHubSectionUiState.Disconnected -> GitHubRepoPickerUiState.Disconnected(message)
        is GitHubSectionUiState.Connected ->
            if (repositories.isEmpty()) GitHubRepoPickerUiState.Empty else GitHubRepoPickerUiState.Ready(repositories)
    }

internal fun cacRepoPickerAllowsSave(
    state: GitHubSectionUiState?,
    selectedRepository: String,
): Boolean = repoPickerAllowsSubmit(state?.toRepoPickerUiState(), selectedRepository)

@Composable
internal fun GitHubRepoPicker(
    state: GitHubSectionUiState,
    selectedRepository: String,
    actions: GitHubRepoPickerActions,
    modifier: Modifier = Modifier,
) {
    SharedGitHubRepoPicker(
        state = state.toRepoPickerUiState(),
        selectedRepository = selectedRepository,
        actions = actions,
        copy = settingsRepoPickerCopy,
        modifier = modifier,
    )
}
