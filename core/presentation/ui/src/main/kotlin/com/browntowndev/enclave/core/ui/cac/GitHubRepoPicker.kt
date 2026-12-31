package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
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

/** One headed group of Ready rows when a caller supplies custom [GitHubRepoPicker] sections. */
@Immutable
data class GitHubRepoPickerSection(
    val header: String? = null,
    val repositories: List<String>,
)

internal data class RepoPickerReadyContentArgs(
    val state: GitHubRepoPickerUiState.Ready,
    val selectedRepository: String,
    val actions: GitHubRepoPickerActions,
    val copy: GitHubRepoPickerCopy,
    val sections: List<GitHubRepoPickerSection>?,
    val radioSelection: Boolean,
    val leadingIcon: (@Composable () -> Unit)?,
    val footer: (@Composable () -> Unit)?,
    val grouped: Boolean,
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

/**
 * Shared GitHub repo picker (ENC-1024). Defaults render the flat Ready list
 * used by existing callers; [sections] switches Ready to headed groups keyed
 * by header and repo slug, [radioSelection] switches rows to radio semantics,
 * [leadingIcon] is shown before each Ready row, and [footer] renders after
 * Ready rows (callers hosting their own prompt/continue chrome there).
 */
// ENC-943 (LongParameterList, 10 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun GitHubRepoPicker(
    state: GitHubRepoPickerUiState,
    selectedRepository: String,
    actions: GitHubRepoPickerActions,
    copy: GitHubRepoPickerCopy,
    modifier: Modifier = Modifier,
    sections: List<GitHubRepoPickerSection>? = null,
    radioSelection: Boolean = false,
    leadingIcon: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    grouped: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (state) {
            GitHubRepoPickerUiState.Hidden -> Unit
            GitHubRepoPickerUiState.Loading -> RepoPickerLoadingContent(copy)
            is GitHubRepoPickerUiState.Failed -> RepoPickerFailedContent(state = state, copy = copy, actions = actions)
            is GitHubRepoPickerUiState.Disconnected ->
                RepoPickerDisconnectedContent(state = state, copy = copy, actions = actions)
            GitHubRepoPickerUiState.Empty -> RepoPickerEmptyContent(copy = copy, actions = actions)
            is GitHubRepoPickerUiState.Ready ->
                RepoPickerReadyContent(
                    repoPickerReadyContentArgs = RepoPickerReadyContentArgs(
                        state = state,
                        selectedRepository = selectedRepository,
                        actions = actions,
                        copy = copy,
                        sections = sections,
                        radioSelection = radioSelection,
                        leadingIcon = leadingIcon,
                        footer = footer,
                        grouped = grouped,
                    ),
                )
        }
    }
}

@Composable
private fun RepoPickerLoadingContent(copy: GitHubRepoPickerCopy) {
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
}

@Composable
private fun RepoPickerFailedContent(
    state: GitHubRepoPickerUiState.Failed,
    copy: GitHubRepoPickerCopy,
    actions: GitHubRepoPickerActions,
) {
    RepoPickerMutedText(state.message.ifBlank { copy.failed })
    EnclaveTextButton(text = copy.retry, onClick = actions.onRetry)
}

@Composable
private fun RepoPickerDisconnectedContent(
    state: GitHubRepoPickerUiState.Disconnected,
    copy: GitHubRepoPickerCopy,
    actions: GitHubRepoPickerActions,
) {
    RepoPickerMutedText(copy.connectPrompt)
    state.message?.let { Text(text = it, color = EnclaveThemeAccessor.colors.error) }
    EnclaveTextButton(text = copy.connectAction, onClick = actions.onConnect)
}

@Composable
private fun RepoPickerEmptyContent(
    copy: GitHubRepoPickerCopy,
    actions: GitHubRepoPickerActions,
) {
    RepoPickerMutedText(copy.empty)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        EnclaveTextButton(text = copy.retry, onClick = actions.onRetry)
        // ENC-1338: the manage action re-enters the daemon connect flow.
        EnclaveTextButton(text = copy.manageApp, onClick = actions.onConnect)
    }
}

@Composable
internal fun RepoPickerChoosePrompt(text: String) {
    Text(
        text = text,
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
}

@Composable
internal fun RepoPickerMutedText(text: String) {
    Text(
        text = text,
        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
}
