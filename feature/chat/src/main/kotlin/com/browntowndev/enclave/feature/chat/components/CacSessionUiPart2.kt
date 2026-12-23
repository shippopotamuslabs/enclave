package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserChevron
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserDividedItems
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserGroup
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserIconSlot
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.filteredByChooserQuery
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.feature.chat.R

// ENC-943 (LongParameterList, 10 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
internal fun CacSessionChooserContent(
    chooser: CacSessionChooserUiState,
    onEnvironmentSelected: (String) -> Unit,
    onStartClick: () -> Unit,
    repoPickerActions: GitHubRepoPickerActions = GitHubRepoPickerActions(),
    onSearchQueryChange: (String) -> Unit = {},
    onFromGitHubClick: () -> Unit = {},
    onRepoPickerBack: () -> Unit = {},
    onRepoPickerContinueClick: () -> Unit = {},
    onManualEnvironmentClick: () -> Unit = {},
    onRetryEnvironmentsLoad: () -> Unit = {},
) {
    val resources = androidx.compose.ui.platform.LocalResources.current
    val browseQuery = (chooser.step as? CacChooserStepUi.Browse)?.searchQuery.orEmpty()
    val filteredEnvironments = rememberFilteredChooserEnvironments(chooser.environments, browseQuery)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val pickerStep = chooser.step as? CacChooserStepUi.RepoPicker
        if (pickerStep != null) {
            ChooserRepoPickerStep(
                chooserRepoPickerStepArgs = ChooserRepoPickerStepArgs(
                    chooser = chooser,
                    pickerStep = pickerStep,
                    repoPickerActions = repoPickerActions,
                    onSearchQueryChange = onSearchQueryChange,
                    onRepoPickerBack = onRepoPickerBack,
                    onRepoPickerContinueClick = onRepoPickerContinueClick,
                ),
            )
            return@Column
        }

        ChooserBrowseContent(
            chooser = chooser,
            filteredEnvironments = filteredEnvironments,
            browseQuery = browseQuery,
            resources = resources,
            callbacks =
                ChooserBrowseCallbacks(
                    onSearchQueryChange = onSearchQueryChange,
                    onFromGitHubClick = onFromGitHubClick,
                    onManualEnvironmentClick = onManualEnvironmentClick,
                    onRetryEnvironmentsLoad = onRetryEnvironmentsLoad,
                    onEnvironmentSelected = onEnvironmentSelected,
                    onStartClick = onStartClick,
                ),
        )
    }
}

@Composable
internal fun rememberFilteredChooserEnvironments(
    environments: List<com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi>,
    browseQuery: String,
): List<com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi> =
    remember(environments, browseQuery) {
        environments.filteredByChooserQuery(browseQuery)
    }

internal class ChooserBrowseCallbacks(
    val onSearchQueryChange: (String) -> Unit,
    val onFromGitHubClick: () -> Unit,
    val onManualEnvironmentClick: () -> Unit,
    val onRetryEnvironmentsLoad: () -> Unit,
    val onEnvironmentSelected: (String) -> Unit,
    val onStartClick: () -> Unit,
)

@Composable
internal fun ChooserBrowseContent(
    chooser: CacSessionChooserUiState,
    filteredEnvironments: List<com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi>,
    browseQuery: String,
    resources: android.content.res.Resources,
    callbacks: ChooserBrowseCallbacks,
) {
    Text(
        text = stringResource(R.string.cac_chooser_title),
        style = EnclaveThemeAccessor.spec.typography.titleMedium,
        color = EnclaveThemeAccessor.colors.textPrimary,
    )
    EnclaveSearchField(
        value = browseQuery,
        onValueChange = callbacks.onSearchQueryChange,
        placeholder = stringResource(R.string.cac_chooser_search),
        shape = CircleShape,
    )
    ChooserSectionHeader(text = stringResource(R.string.cac_chooser_new_environment))
    ChooserNewEnvironmentSection(
        showGitHubRow = chooser.repoPicker != GitHubRepoPickerUiState.Hidden,
        onFromGitHubClick = callbacks.onFromGitHubClick,
        onManualEnvironmentClick = callbacks.onManualEnvironmentClick,
    )
    ChooserSectionHeader(text = stringResource(R.string.cac_chooser_existing_title))
    ChooserExistingLoadFailureRow(
        envLoadFailed = chooser.envLoadFailed,
        hasEnvironments = chooser.environments.isNotEmpty(),
        onRetryEnvironmentsLoad = callbacks.onRetryEnvironmentsLoad,
    )
    ChooserEnvironmentsGroup(
        chooser = chooser,
        filteredEnvironments = filteredEnvironments,
        browseQuery = browseQuery,
        resources = resources,
        onEnvironmentSelected = callbacks.onEnvironmentSelected,
    )
    ChooserStartSection(
        chooser = chooser,
        onManualEnvironmentClick = callbacks.onManualEnvironmentClick,
        onStartClick = callbacks.onStartClick,
    )
}

@Composable
internal fun ChooserNewEnvironmentSection(
    showGitHubRow: Boolean,
    onFromGitHubClick: () -> Unit,
    onManualEnvironmentClick: () -> Unit,
) {
    EnclaveChooserGroup {
        val newEnvironmentRows =
            buildList {
                if (showGitHubRow) add("github")
                add("empty")
            }
        EnclaveChooserDividedItems(newEnvironmentRows) { row ->
            when (row) {
                "github" ->
                    EnclaveChooserRow(
                        title = stringResource(R.string.cac_chooser_from_github),
                        subtitle = stringResource(R.string.cac_chooser_from_github_subtitle),
                        leading = {
                            EnclaveChooserIconSlot {
                                Icon(
                                    painter = painterResource(R.drawable.ic_github_mark),
                                    contentDescription = null,
                                    tint = EnclaveThemeAccessor.colors.textPrimary,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        },
                        trailing = { EnclaveChooserChevron() },
                        onClick = onFromGitHubClick,
                    )
                else ->
                    EnclaveChooserRow(
                        title = stringResource(R.string.cac_chooser_empty_environment),
                        subtitle = stringResource(R.string.cac_chooser_empty_subtitle),
                        leading = {
                            EnclaveChooserIconSlot {
                                Icon(
                                    imageVector = Icons.Filled.AddBox,
                                    contentDescription = null,
                                    tint = EnclaveThemeAccessor.colors.textPrimary,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        },
                        trailing = { EnclaveChooserChevron() },
                        onClick = onManualEnvironmentClick,
                    )
            }
        }
    }
}

@Composable
internal fun ChooserExistingLoadFailureRow(
    envLoadFailed: Boolean,
    hasEnvironments: Boolean,
    onRetryEnvironmentsLoad: () -> Unit,
) {
    // On load failure the coordinator has already seeded any saved-default
    // row into environments; render filteredEnvironments directly and put
    // the failure by the section label.
    if (!envLoadFailed) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text =
                stringResource(
                    if (hasEnvironments) {
                        R.string.cac_chooser_env_load_failed
                    } else {
                        R.string.cac_chooser_env_load_failed_short
                    },
                ),
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.weight(1f),
        )
        EnclaveTextButton(
            text = stringResource(R.string.cac_chooser_retry),
            onClick = onRetryEnvironmentsLoad,
        )
    }
}

internal fun suppressesEmptyFailureGroup(
    chooser: CacSessionChooserUiState,
    browseQuery: String,
): Boolean =
    chooser.envLoadFailed &&
        chooser.environments.isEmpty() &&
        browseQuery.isBlank() &&
        !chooser.isLoadingEnvironments
