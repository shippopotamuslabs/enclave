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
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

internal const val GITHUB_INSTALLATIONS_URL = "https://github.com/settings/installations"

@Immutable
data class GitHubRepoPickerActions(
    val onRepositorySelected: (String) -> Unit = {},
    val onConnect: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpenInstallations: () -> Unit = {},
)

/** Grouped GitHub section actions (ENC-1024): one holder instead of threading four callbacks. */
@Immutable
data class GitHubSectionActions(
    val onConnect: () -> Unit = {},
    val onDisconnect: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpenInstallations: () -> Unit = {},
)

@Composable
internal fun GitHubConnectionSection(
    state: GitHubSectionUiState,
    actions: GitHubSectionActions,
    modifier: Modifier = Modifier,
) {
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
                        EnclaveTextButton(text = "Retry", onClick = actions.onRetry)
                    }
                    is GitHubSectionUiState.Disconnected -> {
                        Text(text = "Connect your GitHub account.")
                        state.message?.let { GitHubErrorText(it) }
                        EnclaveTextButton(text = "Connect", onClick = actions.onConnect)
                    }
                    is GitHubSectionUiState.Connected -> {
                        Text(text = "GitHub: connected as ${state.accountLogin}")
                        Text(
                            text = if (state.repositories.size == 1) "1 repository" else "${state.repositories.size} repositories",
                            color = EnclaveThemeAccessor.colors.textMuted,
                        )
                        state.message?.let { GitHubErrorText(it) }
                        Text(
                            text = "Uninstall the GitHub App on GitHub to remove its access.",
                            color = EnclaveThemeAccessor.colors.textMuted,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            EnclaveTextButton(text = "Reconnect", onClick = actions.onConnect, enabled = !state.isBusy)
                            EnclaveTextButton(text = "Disconnect", onClick = actions.onDisconnect, enabled = !state.isBusy)
                            EnclaveTextButton(text = "Manage app on GitHub", onClick = actions.onOpenInstallations)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GitHubErrorText(message: String) {
    Text(text = message, color = MaterialTheme.colorScheme.onErrorContainer)
}
