package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserChevron
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserDividedItems
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserGroup
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserIconSlot
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.CacChooserDrillDownActions
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.ChooserDrillDownStepArgs
import com.browntowndev.enclave.feature.chat.R
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.filteredByChooserQuery

// ENC-1437 (LongParameterList, kept): chooser hoisting surface forwarded by CacSessionChooserBottomSheet; repo-picker actions are already grouped, remaining lambdas are distinct chooser steps.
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
    drillDownActions: CacChooserDrillDownActions = CacChooserDrillDownActions(),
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
        val detailStep = chooser.step as? CacChooserStepUi.EnvironmentDetail
        if (detailStep != null) {
            ChooserEnvironmentDrillDownStep(
                ChooserDrillDownStepArgs(
                    chooser = chooser,
                    detail = detailStep,
                    onSearchQueryChange = onSearchQueryChange,
                    onStartClick = onStartClick,
                    actions = drillDownActions,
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
                    onEnvironmentSelected = { envName ->
                        onEnvironmentSelected(envName)
                        drillDownActions.onEnvironmentDrillDown(envName)
                    },
                    onStartClick = onStartClick,
                ),
        )
    }
}

@Composable
internal fun rememberFilteredChooserEnvironments(
    environments: List<WorkbenchEnvironmentRowUi>,
    browseQuery: String,
): List<WorkbenchEnvironmentRowUi> =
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
    filteredEnvironments: List<WorkbenchEnvironmentRowUi>,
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
        enabled = chooser.canStart,
        modifier = Modifier.fillMaxWidth(),
    )
}
