package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
internal fun cacRepoPickerAllowsSave(state: GitHubSectionUiState?, selectedRepository: String): Boolean =
    when (state) {
        null, GitHubSectionUiState.Hidden -> true
        is GitHubSectionUiState.Connected -> selectedRepository in state.repositories
        else -> false
    }
@Composable
internal fun GitHubRepoPicker(
    state: GitHubSectionUiState,
    selectedRepository: String,
    actions: GitHubRepoPickerActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = "Repository", color = EnclaveThemeAccessor.colors.textMuted)
        when (state) {
            GitHubSectionUiState.Hidden -> Unit
            GitHubSectionUiState.Loading -> Text(text = "Loading your repositories...")
            is GitHubSectionUiState.Failed -> {
                Text(text = state.message)
                EnclaveTextButton(text = "Retry", onClick = actions.onRetry)
            }
            is GitHubSectionUiState.Disconnected -> {
                Text(text = "Connect GitHub to choose a repository.")
                state.message?.let { Text(text = it, color = MaterialTheme.colorScheme.onErrorContainer) }
                EnclaveTextButton(text = "Connect GitHub", onClick = actions.onConnect)
            }
            is GitHubSectionUiState.Connected ->
                if (state.repositories.isEmpty()) {
                    Text(text = "No repositories found. Add one on GitHub, then try again.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EnclaveTextButton(text = "Retry", onClick = actions.onRetry)
                        EnclaveTextButton(text = "Manage app on GitHub", onClick = actions.onOpenInstallations)
                    }
                } else {
                    state.repositories.forEach { repository ->
                        val rowMod =
                            Modifier.fillMaxWidth().clickable { actions.onRepositorySelected(repository) }.padding(vertical = 10.dp)
                        Row(modifier = rowMod, verticalAlignment = Alignment.CenterVertically) {
                            Text(text = repository, modifier = Modifier.weight(1f), color = EnclaveThemeAccessor.colors.textPrimary)
                            if (repository == selectedRepository) Icon(Icons.Filled.CheckCircle, contentDescription = null)
                        }
                    }
                    state.message?.let { Text(text = it, color = MaterialTheme.colorScheme.onErrorContainer) }
                    if (selectedRepository !in state.repositories) {
                        Text(text = "Choose a repository to continue.", color = EnclaveThemeAccessor.colors.textMuted)
                    }
                }
        }
    }
}

