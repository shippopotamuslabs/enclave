package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun RepoPickerReadyContent(
    repoPickerReadyContentArgs: RepoPickerReadyContentArgs,
) {
    val readySections =
        repoPickerReadyContentArgs.sections ?: listOf(GitHubRepoPickerSection(repositories = repoPickerReadyContentArgs.state.repositories))
    when {
        repoPickerReadyContentArgs.sections != null && repoPickerReadyContentArgs.grouped ->
            RepoPickerGroupedSectionedList(
                readySections = readySections,
                selectedRepository = repoPickerReadyContentArgs.selectedRepository,
                radioSelection = repoPickerReadyContentArgs.radioSelection,
                leadingIcon = repoPickerReadyContentArgs.leadingIcon,
                onRepositorySelected = repoPickerReadyContentArgs.actions.onRepositorySelected,
            )
        repoPickerReadyContentArgs.sections != null ->
            RepoPickerSectionedList(
                readySections = readySections,
                selectedRepository = repoPickerReadyContentArgs.selectedRepository,
                radioSelection = repoPickerReadyContentArgs.radioSelection,
                leadingIcon = repoPickerReadyContentArgs.leadingIcon,
                onRepositorySelected = repoPickerReadyContentArgs.actions.onRepositorySelected,
            )
        repoPickerReadyContentArgs.grouped -> {
            GroupedRepositoryRows(
                repositories = readySections.single().repositories,
                selectedRepository = repoPickerReadyContentArgs.selectedRepository,
                radioSelection = repoPickerReadyContentArgs.radioSelection,
                leadingIcon = repoPickerReadyContentArgs.leadingIcon,
                onRepositorySelected = repoPickerReadyContentArgs.actions.onRepositorySelected,
            )
            if (repoPickerReadyContentArgs.selectedRepository !in repoPickerReadyContentArgs.state.repositories) {
                RepoPickerChoosePrompt(repoPickerReadyContentArgs.copy.choosePrompt)
            }
        }
        else -> {
            readySections.single().repositories.forEach { repository ->
                RepoPickerReadyRow(
                    repoPickerReadyRowArgs = RepoPickerReadyRowArgs(
                        repository = repository,
                        selected = repository == repoPickerReadyContentArgs.selectedRepository,
                        radioSelection = repoPickerReadyContentArgs.radioSelection,
                        leadingIcon = repoPickerReadyContentArgs.leadingIcon,
                        onClick = { repoPickerReadyContentArgs.actions.onRepositorySelected(repository) },
                    ),
                )
            }
            if (repoPickerReadyContentArgs.selectedRepository !in repoPickerReadyContentArgs.state.repositories) {
                RepoPickerChoosePrompt(repoPickerReadyContentArgs.copy.choosePrompt)
            }
        }
    }
    repoPickerReadyContentArgs.footer?.invoke()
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
                    repoPickerGroupedLazyRowArgs = RepoPickerGroupedLazyRowArgs(
                        repository = repository,
                        selected = repository == selectedRepository,
                        radioSelection = radioSelection,
                        leadingIcon = leadingIcon,
                        isFirst = index == 0,
                        isLast = index == section.repositories.lastIndex,
                        showDivider = index > 0,
                        onClick = { onRepositorySelected(repository) },
                    ),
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
                    repoPickerReadyRowArgs = RepoPickerReadyRowArgs(
                        repository = repository,
                        selected = repository == selectedRepository,
                        radioSelection = radioSelection,
                        leadingIcon = leadingIcon,
                        onClick = { onRepositorySelected(repository) },
                    ),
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
