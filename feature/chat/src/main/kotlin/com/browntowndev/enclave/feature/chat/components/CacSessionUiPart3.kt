package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserDividedItems
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserGroup
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserIconSlot
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserInfoRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.workbench.WorkbenchStatusText
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPicker
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerSection
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.cac.repoPickerAllowsSubmit
import com.browntowndev.enclave.feature.chat.R

@Composable
internal fun ChooserEnvironmentsGroup(
    chooser: CacSessionChooserUiState,
    filteredEnvironments: List<WorkbenchEnvironmentRowUi>,
    browseQuery: String,
    resources: android.content.res.Resources,
    onEnvironmentSelected: (String) -> Unit,
) {
    // Failed with no saved default: the banner above is the single failure
    // message, so no empty group repeats it below.
    if (suppressesEmptyFailureGroup(chooser, browseQuery)) return
    EnclaveChooserGroup {
        when {
            chooser.isLoadingEnvironments -> {
                EnclaveChooserInfoRow(
                    text = stringResource(R.string.cac_chooser_loading),
                    leading = {
                        EnclaveChooserIconSlot {
                            EnclaveCircularProgressIndicator(modifier = Modifier.size(16.dp))
                        }
                    },
                )
            }
            filteredEnvironments.isEmpty() -> {
                EnclaveChooserInfoRow(
                    text =
                        stringResource(
                            if (browseQuery.isNotBlank()) {
                                R.string.cac_chooser_no_search_results
                            } else {
                                R.string.cac_chooser_no_environments
                            },
                        ),
                )
            }
            else -> {
                EnclaveChooserDividedItems(filteredEnvironments) { environment ->
                    ChooserEnvironmentRow(
                        environment = environment,
                        selected = environment.name == chooser.selectedEnvironment,
                        isJustAdded = environment.name == chooser.justAddedEnvironment,
                        statusText = resources.WorkbenchStatusText(environment.status),
                        onClick = { onEnvironmentSelected(environment.name) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun ChooserStartSection(
    chooser: CacSessionChooserUiState,
    onManualEnvironmentClick: () -> Unit,
    onStartClick: () -> Unit,
) {
    if (chooser.isStartBlocked) {
        Text(
            text = stringResource(R.string.cac_chooser_unpublished_hint),
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        EnclaveTextButton(
            text = stringResource(R.string.cac_chooser_finish_setup),
            onClick = onManualEnvironmentClick,
        )
    }
    EnclavePrimaryButton(
        text = stringResource(R.string.cac_chooser_start),
        onClick = onStartClick,
        enabled =
            !chooser.isLoadingEnvironments &&
                !chooser.isStartBlocked &&
                chooser.selectedEnvironment.isNotBlank() &&
                repoPickerAllowsSubmit(chooser.repoPicker, chooser.project),
        modifier = Modifier.fillMaxWidth(),
    )
}

internal data class ChooserRepoPickerStepArgs(
    val chooser: CacSessionChooserUiState,
    val pickerStep: CacChooserStepUi.RepoPicker,
    val repoPickerActions: GitHubRepoPickerActions,
    val onSearchQueryChange: (String) -> Unit,
    val onRepoPickerBack: () -> Unit,
    val onRepoPickerContinueClick: () -> Unit,
)

@Composable
internal fun ChooserRepoPickerStep(
    chooserRepoPickerStepArgs: ChooserRepoPickerStepArgs,
) {
    ChooserRepoPickerHeader(onRepoPickerBack = chooserRepoPickerStepArgs.onRepoPickerBack)

    EnclaveSearchField(
        value = chooserRepoPickerStepArgs.pickerStep.searchQuery,
        onValueChange = chooserRepoPickerStepArgs.onSearchQueryChange,
        placeholder = stringResource(R.string.cac_chooser_search_repos),
        shape = CircleShape,
    )

    when (val picker = chooserRepoPickerStepArgs.chooser.repoPicker) {
        is GitHubRepoPickerUiState.Disconnected ->
            CacChooserConnectView(message = picker.message, onConnect = chooserRepoPickerStepArgs.repoPickerActions.onConnect)
        GitHubRepoPickerUiState.Hidden ->
            Text(
                text = stringResource(R.string.cac_chooser_picker_unavailable),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        else ->
            ChooserRepoPickerReady(
                chooser = chooserRepoPickerStepArgs.chooser,
                pickerStep = chooserRepoPickerStepArgs.pickerStep,
                picker = picker,
                repoPickerActions = chooserRepoPickerStepArgs.repoPickerActions,
                onRepoPickerContinueClick = chooserRepoPickerStepArgs.onRepoPickerContinueClick,
            )
    }
}

@Composable
internal fun ChooserRepoPickerHeader(onRepoPickerBack: () -> Unit) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClick = onRepoPickerBack),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textPrimary,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.cac_chooser_from_github),
            style = EnclaveThemeAccessor.spec.typography.titleMedium,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
    }
}

@Composable
internal fun ChooserRepoPickerReady(
    chooser: CacSessionChooserUiState,
    pickerStep: CacChooserStepUi.RepoPicker,
    picker: GitHubRepoPickerUiState,
    repoPickerActions: GitHubRepoPickerActions,
    onRepoPickerContinueClick: () -> Unit,
) {
    val ready = picker as? GitHubRepoPickerUiState.Ready
    val sections = ready?.let { chooserPickerSections(chooser, pickerStep, it.repositories) }
    val picked = ready != null && chooser.project.isNotBlank() && chooser.project in ready.repositories
    val isBinding = pickerStep.binding == CacChooserStepUi.RepoPicker.BindState.Binding
    GitHubRepoPicker(
        state = picker,
        selectedRepository = chooser.project,
        actions = repoPickerActions,
        copy = chatRepoPickerCopy(),
        sections = sections,
        radioSelection = true,
        grouped = true,
        leadingIcon = {
            Icon(
                painter = painterResource(R.drawable.ic_github_mark),
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textPrimary,
                modifier = Modifier.size(24.dp),
            )
        },
        footer =
            if (ready == null) {
                null
            } else {
                {
                    ChooserRepoPickerFooter(
                        chooserRepoPickerFooterArgs = ChooserRepoPickerFooterArgs(
                            chooser = chooser,
                            pickerStep = pickerStep,
                            sections = sections.orEmpty(),
                            picked = picked,
                            isBinding = isBinding,
                            onContinueClick = onRepoPickerContinueClick,
                        ),
                    )
                }
            },
    )
}

@Composable
internal fun chooserPickerSections(
    chooser: CacSessionChooserUiState,
    pickerStep: CacChooserStepUi.RepoPicker,
    repositories: List<String>,
): List<GitHubRepoPickerSection> {
    val recentHeader = stringResource(R.string.cac_chooser_recent_repos)
    val allHeader = stringResource(R.string.cac_chooser_all_repos)
    val boundSlugs = chooser.environments.mapTo(hashSetOf()) { it.repoSlug }.filter { it.isNotBlank() }.toSet()
    val query = pickerStep.searchQuery.trim()
    fun matches(repo: String) = query.isEmpty() || repo.contains(query, ignoreCase = true)
    val recent = repositories.filter { it in boundSlugs && matches(it) }
    val all = repositories.filter { it !in boundSlugs && matches(it) }
    return buildList {
        if (recent.isNotEmpty()) add(GitHubRepoPickerSection(header = recentHeader, repositories = recent))
        if (all.isNotEmpty()) add(GitHubRepoPickerSection(header = allHeader, repositories = all))
    }
}

internal data class ChooserRepoPickerFooterArgs(
    val chooser: CacSessionChooserUiState,
    val pickerStep: CacChooserStepUi.RepoPicker,
    val sections: List<GitHubRepoPickerSection>,
    val picked: Boolean,
    val isBinding: Boolean,
    val onContinueClick: () -> Unit,
)

@Composable
internal fun ChooserRepoPickerFooter(
    chooserRepoPickerFooterArgs: ChooserRepoPickerFooterArgs,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ChooserRepoPickerFooterMessages(
            chooser = chooserRepoPickerFooterArgs.chooser,
            pickerStep = chooserRepoPickerFooterArgs.pickerStep,
            sections = chooserRepoPickerFooterArgs.sections,
            picked = chooserRepoPickerFooterArgs.picked,
        )
        EnclavePrimaryButton(
            text =
                stringResource(if (chooserRepoPickerFooterArgs.isBinding) R.string.cac_chooser_binding else R.string.cac_chooser_continue),
            onClick = chooserRepoPickerFooterArgs.onContinueClick,
            enabled = chooserRepoPickerFooterArgs.picked && !chooserRepoPickerFooterArgs.isBinding,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
