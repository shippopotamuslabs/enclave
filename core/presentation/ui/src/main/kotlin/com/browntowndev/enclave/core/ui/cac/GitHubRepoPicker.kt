package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/** Shared presentation state for GitHub repository pickers (ENC-1024). Carries no tokens or ids. */
@Immutable
sealed interface GitHubRepoPickerUiState {
    data object Hidden : GitHubRepoPickerUiState

    data object Loading : GitHubRepoPickerUiState

    data class Failed(val message: String = "") : GitHubRepoPickerUiState

    data class Disconnected(val message: String? = null) : GitHubRepoPickerUiState

    data object Empty : GitHubRepoPickerUiState

    data class Ready(val repositories: List<String>) : GitHubRepoPickerUiState
}

/** Grouped callbacks for [GitHubRepoPicker] (ENC-1024). */
@Immutable
data class GitHubRepoPickerActions(
    val onRepositorySelected: (String) -> Unit = {},
    val onConnect: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpenInstallations: () -> Unit = {},
)

/** Caller-supplied copy for [GitHubRepoPicker] so chat resources and settings strings stay intact. */
@Immutable
data class GitHubRepoPickerCopy(
    val loading: String,
    val failed: String,
    val connectPrompt: String,
    val connectAction: String,
    val empty: String,
    val manageApp: String,
    val retry: String,
    val choosePrompt: String,
    val showLoadingSpinner: Boolean = false,
)

/** Single enablement rule: submit is allowed only when hidden or when [selectedRepository] is in [Ready]. */
fun repoPickerAllowsSubmit(
    state: GitHubRepoPickerUiState?,
    selectedRepository: String,
): Boolean =
    when (state) {
        null, GitHubRepoPickerUiState.Hidden -> true
        is GitHubRepoPickerUiState.Ready -> selectedRepository in state.repositories
        else -> false
    }

@Composable
fun GitHubRepoPicker(
    state: GitHubRepoPickerUiState,
    selectedRepository: String,
    actions: GitHubRepoPickerActions,
    copy: GitHubRepoPickerCopy,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (state) {
            GitHubRepoPickerUiState.Hidden -> Unit
            GitHubRepoPickerUiState.Loading ->
                if (copy.showLoadingSpinner) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EnclaveCircularProgressIndicator(modifier = Modifier.size(16.dp))
                        RepoPickerMutedText(copy.loading)
                    }
                } else {
                    Text(text = copy.loading)
                }
            is GitHubRepoPickerUiState.Failed -> {
                RepoPickerMutedText(state.message.ifBlank { copy.failed })
                EnclaveTextButton(text = copy.retry, onClick = actions.onRetry)
            }
            is GitHubRepoPickerUiState.Disconnected -> {
                RepoPickerMutedText(copy.connectPrompt)
                state.message?.let { Text(text = it, color = MaterialTheme.colorScheme.onErrorContainer) }
                EnclaveTextButton(text = copy.connectAction, onClick = actions.onConnect)
            }
            GitHubRepoPickerUiState.Empty -> {
                RepoPickerMutedText(copy.empty)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EnclaveTextButton(text = copy.retry, onClick = actions.onRetry)
                    EnclaveTextButton(text = copy.manageApp, onClick = actions.onOpenInstallations)
                }
            }
            is GitHubRepoPickerUiState.Ready -> {
                state.repositories.forEach { repository ->
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { actions.onRepositorySelected(repository) }
                                .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = repository,
                            modifier = Modifier.weight(1f),
                            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                            color = EnclaveThemeAccessor.colors.textPrimary,
                        )
                        if (repository == selectedRepository) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = EnclaveThemeAccessor.colors.textPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                if (selectedRepository !in state.repositories) {
                    Text(
                        text = copy.choosePrompt,
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun RepoPickerMutedText(text: String) {
    Text(
        text = text,
        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
}
