package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserDividedItems
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserGroup
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserIconSlot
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

/** One headed group of Ready rows when a caller supplies custom [GitHubRepoPicker] sections. */
@Immutable
data class GitHubRepoPickerSection(
    val header: String? = null,
    val repositories: List<String>,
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
                    state = state,
                    selectedRepository = selectedRepository,
                    actions = actions,
                    copy = copy,
                    sections = sections,
                    radioSelection = radioSelection,
                    leadingIcon = leadingIcon,
                    footer = footer,
                    grouped = grouped,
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
        EnclaveTextButton(text = copy.manageApp, onClick = actions.onOpenInstallations)
    }
}

@Composable
private fun RepoPickerReadyContent(
    state: GitHubRepoPickerUiState.Ready,
    selectedRepository: String,
    actions: GitHubRepoPickerActions,
    copy: GitHubRepoPickerCopy,
    sections: List<GitHubRepoPickerSection>?,
    radioSelection: Boolean,
    leadingIcon: (@Composable () -> Unit)?,
    footer: (@Composable () -> Unit)?,
    grouped: Boolean,
) {
    val readySections = sections ?: listOf(GitHubRepoPickerSection(repositories = state.repositories))
    when {
        sections != null && grouped ->
            RepoPickerGroupedSectionedList(
                readySections = readySections,
                selectedRepository = selectedRepository,
                radioSelection = radioSelection,
                leadingIcon = leadingIcon,
                onRepositorySelected = actions.onRepositorySelected,
            )
        sections != null ->
            RepoPickerSectionedList(
                readySections = readySections,
                selectedRepository = selectedRepository,
                radioSelection = radioSelection,
                leadingIcon = leadingIcon,
                onRepositorySelected = actions.onRepositorySelected,
            )
        grouped -> {
            GroupedRepositoryRows(
                repositories = readySections.single().repositories,
                selectedRepository = selectedRepository,
                radioSelection = radioSelection,
                leadingIcon = leadingIcon,
                onRepositorySelected = actions.onRepositorySelected,
            )
            if (selectedRepository !in state.repositories) {
                RepoPickerChoosePrompt(copy.choosePrompt)
            }
        }
        else -> {
            readySections.single().repositories.forEach { repository ->
                RepoPickerReadyRow(
                    repository = repository,
                    selected = repository == selectedRepository,
                    radioSelection = radioSelection,
                    leadingIcon = leadingIcon,
                    onClick = { actions.onRepositorySelected(repository) },
                )
            }
            if (selectedRepository !in state.repositories) {
                RepoPickerChoosePrompt(copy.choosePrompt)
            }
        }
    }
    footer?.invoke()
}

@Composable
private fun RepoPickerGroupedSectionedList(
    readySections: List<GitHubRepoPickerSection>,
    selectedRepository: String,
    radioSelection: Boolean,
    leadingIcon: (@Composable () -> Unit)?,
    onRepositorySelected: (String) -> Unit,
) {
    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
        readySections.forEach { section ->
            section.header?.let { header ->
                item(key = "section-$header") { RepoPickerSectionHeader(header) }
            }
            itemsIndexed(
                items = section.repositories,
                key = { _, repository -> "repo-$repository" },
                contentType = { _, _ -> "github_repo_grouped_row" },
            ) { index, repository ->
                RepoPickerGroupedLazyRow(
                    repository = repository,
                    selected = repository == selectedRepository,
                    radioSelection = radioSelection,
                    leadingIcon = leadingIcon,
                    isFirst = index == 0,
                    isLast = index == section.repositories.lastIndex,
                    showDivider = index > 0,
                    onClick = { onRepositorySelected(repository) },
                )
            }
        }
    }
}

@Composable
private fun RepoPickerSectionedList(
    readySections: List<GitHubRepoPickerSection>,
    selectedRepository: String,
    radioSelection: Boolean,
    leadingIcon: (@Composable () -> Unit)?,
    onRepositorySelected: (String) -> Unit,
) {
    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
        readySections.forEach { section ->
            section.header?.let { header ->
                item(key = "section-$header") { RepoPickerSectionHeader(header) }
            }
            items(section.repositories, key = { "repo-$it" }, contentType = { "github_repo_row" }) { repository ->
                RepoPickerReadyRow(
                    repository = repository,
                    selected = repository == selectedRepository,
                    radioSelection = radioSelection,
                    leadingIcon = leadingIcon,
                    onClick = { onRepositorySelected(repository) },
                )
            }
        }
    }
}

@Composable
private fun RepoPickerSectionHeader(header: String) {
    Text(
        text = header,
        style = EnclaveThemeAccessor.spec.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = EnclaveThemeAccessor.colors.textPrimary,
        modifier = Modifier.padding(vertical = 8.dp),
    )
}

@Composable
private fun RepoPickerChoosePrompt(text: String) {
    Text(
        text = text,
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
}

/** Grouped rows in a plain (non-lazy) [EnclaveChooserGroup], divided between rows. */
@Composable
private fun GroupedRepositoryRows(
    repositories: List<String>,
    selectedRepository: String,
    radioSelection: Boolean,
    leadingIcon: (@Composable () -> Unit)?,
    onRepositorySelected: (String) -> Unit,
) {
    EnclaveChooserGroup {
        EnclaveChooserDividedItems(repositories) { repository ->
            RepoPickerReadyRow(
                repository = repository,
                selected = repository == selectedRepository,
                radioSelection = radioSelection,
                leadingIcon = leadingIcon,
                grouped = true,
                onClick = { onRepositorySelected(repository) },
            )
        }
    }
}

/**
 * One lazy grouped row: surfaceVariant background with rounded corners only
 * on the section's first/last row, plus the hairline divider above it, so a
 * section reads as one grouped container without composing all its rows.
 */
@Composable
private fun RepoPickerGroupedLazyRow(
    repository: String,
    selected: Boolean,
    radioSelection: Boolean,
    leadingIcon: (@Composable () -> Unit)?,
    isFirst: Boolean,
    isLast: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val zero = CornerSize(0.dp)
    val radius = (MaterialTheme.shapes.medium as? CornerBasedShape)?.topStart ?: zero
    val shape =
        RoundedCornerShape(
            topStart = if (isFirst) radius else zero,
            topEnd = if (isFirst) radius else zero,
            bottomStart = if (isLast) radius else zero,
            bottomEnd = if (isLast) radius else zero,
        )
    Column(
        modifier =
            Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (showDivider) EnclaveChooserDivider()
        RepoPickerReadyRow(
            repository = repository,
            selected = selected,
            radioSelection = radioSelection,
            leadingIcon = leadingIcon,
            grouped = true,
            onClick = onClick,
        )
    }
}

private fun repoPickerSelectionModifier(
    radioSelection: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
): Modifier =
    if (radioSelection) {
        Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
    } else {
        Modifier.clickable(onClick = onClick)
    }

private fun repoPickerVerticalPadding(
    grouped: Boolean,
    radioSelection: Boolean,
) =
    if (grouped) {
        12.dp
    } else if (radioSelection) {
        6.dp
    } else {
        10.dp
    }

@Composable
private fun RepoPickerReadyRow(
    repository: String,
    selected: Boolean,
    radioSelection: Boolean,
    leadingIcon: (@Composable () -> Unit)?,
    onClick: () -> Unit,
    grouped: Boolean = false,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .then(repoPickerSelectionModifier(radioSelection = radioSelection, selected = selected, onClick = onClick))
                .padding(
                    horizontal = if (grouped) 16.dp else 0.dp,
                    vertical = repoPickerVerticalPadding(grouped = grouped, radioSelection = radioSelection),
                ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RepoPickerLeadingContent(leadingIcon = leadingIcon, grouped = grouped)
        Text(
            text = repository,
            modifier = Modifier.weight(1f),
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
        RepoPickerTrailingIndicator(selected = selected, radioSelection = radioSelection)
    }
}

@Composable
private fun RepoPickerLeadingContent(
    leadingIcon: (@Composable () -> Unit)?,
    grouped: Boolean,
) {
    if (leadingIcon != null) {
        if (grouped) {
            EnclaveChooserIconSlot { leadingIcon() }
        } else {
            leadingIcon()
        }
        Spacer(modifier = Modifier.width(12.dp))
    }
}

@Composable
private fun RepoPickerTrailingIndicator(
    selected: Boolean,
    radioSelection: Boolean,
) {
    if (radioSelection) {
        RepoPickerRadioIndicator(selected = selected)
    } else if (selected) {
        Icon(
            imageVector = Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textPrimary,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun RepoPickerRadioIndicator(selected: Boolean) {
    val ringColor =
        if (selected) EnclaveThemeAccessor.colors.textPrimary else EnclaveThemeAccessor.colors.textMuted
    Box(
        modifier =
            Modifier
                .size(20.dp)
                .border(2.dp, ringColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                modifier =
                    Modifier
                        .size(10.dp)
                        .background(EnclaveThemeAccessor.colors.textPrimary, CircleShape),
            )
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
