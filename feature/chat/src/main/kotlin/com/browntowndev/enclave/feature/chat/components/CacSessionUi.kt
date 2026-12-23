package com.browntowndev.enclave.feature.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserCheck
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserChevron
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserDividedItems
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserGroup
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserIconSlot
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserInfoRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.filteredByChooserQuery
import com.browntowndev.enclave.feature.chat.workbench.WorkbenchStatusText
import com.browntowndev.enclave.feature.chat.workbench.environmentVersionCheckpointSegments
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.CacSessionBannerUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptActions
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptCard
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptCopy
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptUiState
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPicker
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerSection
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerCopy
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.cac.repoPickerAllowsSubmit
import com.browntowndev.enclave.feature.chat.R

/**
 * CAC remote-session chat surfaces (ENC-384): the persistent session banner
 * that rides above the input bar and the session chooser sheet. Rendering only;
 * all state and actions flow through CacSessionCoordinator via ChatUiState.
 */
@Composable
fun CacSessionBanner(
    banner: CacSessionBannerUi?,
    onStopClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onDiffClick: () -> Unit = {},
    onPrClick: () -> Unit = {},
) {
    Column(modifier = modifier.fillMaxWidth()) {
        AnimatedVisibility(
            visible = banner != null,
            enter = fadeIn(),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { -it }),
        ) {
            if (banner != null) {
                CacSessionBannerContent(
                    banner = banner,
                    onStopClick = onStopClick,
                    onDismiss = onDismiss,
                    onDiffClick = onDiffClick,
                    onPrClick = onPrClick,
                )
            }
        }
    }
}

@Composable
private fun CacBannerPhaseIcon(phase: CacSessionPhaseUi) {
    when (phase) {
        CacSessionPhaseUi.STARTING ->
            EnclaveCircularProgressIndicator(modifier = Modifier.size(18.dp))
        CacSessionPhaseUi.RUNNING ->
            Icon(
                imageVector = Icons.Filled.Terminal,
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textPrimary,
                modifier = Modifier.size(18.dp),
            )
        CacSessionPhaseUi.UNKNOWN ->
            Icon(
                imageVector = Icons.Filled.Help,
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.size(18.dp),
            )
        CacSessionPhaseUi.COMPLETE ->
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textPrimary,
                modifier = Modifier.size(18.dp),
            )
        CacSessionPhaseUi.FAILED ->
            Icon(
                imageVector = Icons.Filled.Error,
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.error,
                modifier = Modifier.size(18.dp),
            )
        CacSessionPhaseUi.STOPPED ->
            Icon(
                imageVector = Icons.Filled.Stop,
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.size(18.dp),
            )
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.CacBannerTexts(banner: CacSessionBannerUi) {
    Column(modifier = Modifier.weight(1f)) {
        Text(
            text = bannerPhaseLabel(banner),
            style =
                EnclaveThemeAccessor.spec.typography.bodyMedium
                    .copy(fontWeight = FontWeight.Medium),
            color = EnclaveThemeAccessor.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val detail = listOf(banner.environment, banner.project).filter { it.isNotBlank() }.joinToString(" · ")
        if (detail.isNotBlank()) {
            Text(
                text = detail,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun CacSessionBannerContent(
    banner: CacSessionBannerUi,
    onStopClick: () -> Unit,
    onDismiss: () -> Unit,
    onDiffClick: () -> Unit = {},
    onPrClick: () -> Unit = {},
) {
    val isActive =
        banner.phase == CacSessionPhaseUi.STARTING ||
            banner.phase == CacSessionPhaseUi.RUNNING ||
            banner.phase == CacSessionPhaseUi.UNKNOWN
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(EnclaveThemeAccessor.shapes.panel)
                .background(EnclaveThemeAccessor.colors.surfaceSunken)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CacBannerPhaseIcon(phase = banner.phase)

        Spacer(modifier = Modifier.width(12.dp))

        CacBannerTexts(banner = banner)

        EnclaveTextButton(
            text = stringResource(R.string.cac_banner_diff),
            onClick = onDiffClick,
        )
        EnclaveTextButton(
            text = stringResource(R.string.cac_banner_pr),
            onClick = onPrClick,
        )
        if (isActive) {
            EnclaveTextButton(
                text = stringResource(R.string.cac_banner_stop),
                onClick = onStopClick,
            )
        } else {
            EnclaveIconButton(
                onClick = onDismiss,
                icon = Icons.Filled.Close,
                contentDescription = stringResource(R.string.cac_banner_dismiss),
                iconTint = EnclaveThemeAccessor.colors.textMuted,
                withShadow = false,
            )
        }
    }
}

@Composable
private fun bannerPhaseLabel(banner: CacSessionBannerUi): String =
    when (banner.phase) {
        CacSessionPhaseUi.STARTING ->
            if (banner.environment.isNotBlank()) {
                stringResource(R.string.cac_banner_starting, banner.environment)
            } else {
                stringResource(R.string.cac_banner_running)
            }
        CacSessionPhaseUi.RUNNING -> stringResource(R.string.cac_banner_running)
        CacSessionPhaseUi.UNKNOWN -> stringResource(R.string.cac_banner_unknown)
        CacSessionPhaseUi.COMPLETE -> stringResource(R.string.cac_banner_complete)
        CacSessionPhaseUi.FAILED -> stringResource(R.string.cac_banner_failed)
        CacSessionPhaseUi.STOPPED -> stringResource(R.string.cac_banner_stopped)
    }

/** Runs [onResume] on ON_RESUME, skipping the attach-time dispatch when already resumed (mirrors settings' RefreshOnResume). */
@Composable
private fun RefreshChooserOnResume(onResume: () -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, onResume) {
        var resumedAtAttach = lifecycleOwner.lifecycle.currentState == Lifecycle.State.RESUMED
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (resumedAtAttach) resumedAtAttach = false else onResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CacSessionChooserBottomSheet(
    chooser: CacSessionChooserUiState,
    onEnvironmentSelected: (String) -> Unit,
    onStartClick: () -> Unit,
    onDismiss: () -> Unit,
    repoPickerActions: GitHubRepoPickerActions = GitHubRepoPickerActions(),
    onSearchQueryChange: (String) -> Unit = {},
    onFromGitHubClick: () -> Unit = {},
    onRepoPickerBack: () -> Unit = {},
    onRepoPickerContinueClick: () -> Unit = {},
    onManualEnvironmentClick: () -> Unit = {},
    onChooserResume: () -> Unit = {},
    onRetryEnvironmentsLoad: () -> Unit = {},
) {
    // Returning from the GitHub connect browser flow resumes the sheet:
    // silently refresh the picker so Disconnected flips to Ready (ENC-1130).
    RefreshChooserOnResume(onChooserResume)
    EnclaveModalBottomSheet(onDismissRequest = onDismiss) {
        CacSessionChooserContent(
            chooser = chooser,
            onEnvironmentSelected = onEnvironmentSelected,
            onStartClick = onStartClick,
            repoPickerActions = repoPickerActions,
            onSearchQueryChange = onSearchQueryChange,
            onFromGitHubClick = onFromGitHubClick,
            onRepoPickerBack = onRepoPickerBack,
            onRepoPickerContinueClick = onRepoPickerContinueClick,
            onManualEnvironmentClick = onManualEnvironmentClick,
            onRetryEnvironmentsLoad = onRetryEnvironmentsLoad,
        )
    }
}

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
private fun rememberFilteredChooserEnvironments(
    environments: List<com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi>,
    browseQuery: String,
): List<com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi> =
    remember(environments, browseQuery) {
        environments.filteredByChooserQuery(browseQuery)
    }

private class ChooserBrowseCallbacks(
    val onSearchQueryChange: (String) -> Unit,
    val onFromGitHubClick: () -> Unit,
    val onManualEnvironmentClick: () -> Unit,
    val onRetryEnvironmentsLoad: () -> Unit,
    val onEnvironmentSelected: (String) -> Unit,
    val onStartClick: () -> Unit,
)

@Composable
private fun ChooserBrowseContent(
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
private fun ChooserNewEnvironmentSection(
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
private fun ChooserExistingLoadFailureRow(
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

private fun suppressesEmptyFailureGroup(
    chooser: CacSessionChooserUiState,
    browseQuery: String,
): Boolean =
    chooser.envLoadFailed &&
        chooser.environments.isEmpty() &&
        browseQuery.isBlank() &&
        !chooser.isLoadingEnvironments

@Composable
private fun ChooserEnvironmentsGroup(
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
private fun ChooserStartSection(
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

private data class ChooserRepoPickerStepArgs(
    val chooser: CacSessionChooserUiState,
    val pickerStep: CacChooserStepUi.RepoPicker,
    val repoPickerActions: GitHubRepoPickerActions,
    val onSearchQueryChange: (String) -> Unit,
    val onRepoPickerBack: () -> Unit,
    val onRepoPickerContinueClick: () -> Unit,
)

@Composable
private fun ChooserRepoPickerStep(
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
private fun ChooserRepoPickerHeader(onRepoPickerBack: () -> Unit) {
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
private fun ChooserRepoPickerReady(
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
private fun chooserPickerSections(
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

private data class ChooserRepoPickerFooterArgs(
    val chooser: CacSessionChooserUiState,
    val pickerStep: CacChooserStepUi.RepoPicker,
    val sections: List<GitHubRepoPickerSection>,
    val picked: Boolean,
    val isBinding: Boolean,
    val onContinueClick: () -> Unit,
)

@Composable
private fun ChooserRepoPickerFooter(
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

@Composable
private fun ChooserRepoPickerFooterMessages(
    chooser: CacSessionChooserUiState,
    pickerStep: CacChooserStepUi.RepoPicker,
    sections: List<GitHubRepoPickerSection>,
    picked: Boolean,
) {
    if (pickerStep.searchQuery.isNotBlank() && sections.all { it.repositories.isEmpty() }) {
        Text(
            text = stringResource(R.string.cac_chooser_no_repo_results),
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
    if (pickerStep.binding == CacChooserStepUi.RepoPicker.BindState.Failed) {
        Text(
            text = stringResource(R.string.cac_chooser_bind_failed),
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.error,
        )
    }
    if (!picked) {
        Text(
            text =
                if (chooser.selectedEnvironment.isNotBlank()) {
                    stringResource(R.string.cac_chooser_picker_hint_env, chooser.selectedEnvironment)
                } else {
                    stringResource(R.string.cac_chooser_picker_hint)
                },
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}



/**
 * In-place GitHub connect view for the chooser's repo section (ENC-1130):
 * shown instead of the shared picker while Disconnected. [message] carries
 * the last connect failure and stays visible above the button until the
 * picker reloads on resume.
 */
@Composable
private fun CacChooserConnectView(
    message: String?,
    onConnect: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_github_mark),
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textPrimary,
            modifier = Modifier.size(40.dp),
        )
        Text(
            text = stringResource(R.string.cac_chooser_connect_body),
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (!message.isNullOrBlank()) {
            Text(
                text = message,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.error,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        EnclavePrimaryButton(
            text = stringResource(R.string.cac_chooser_repo_connect_action),
            onClick = onConnect,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ChooserSectionHeader(text: String) {
    Text(
        text = text,
        style = EnclaveThemeAccessor.spec.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = EnclaveThemeAccessor.colors.textPrimary,
    )
}

@Composable
private fun ChooserEnvironmentRow(
    environment: WorkbenchEnvironmentRowUi,
    selected: Boolean,
    statusText: String,
    onClick: () -> Unit,
    isJustAdded: Boolean = false,
) {
    val resources = androidx.compose.ui.platform.LocalResources.current
    val details =
        buildList {
            if (environment.repoSlug.isNotBlank()) add(environment.repoSlug)
            addAll(resources.environmentVersionCheckpointSegments(environment.version, environment.checkpointRef))
        }
    EnclaveChooserRow(
        title = environment.name,
        subtitle = details.joinToString(" · ").ifBlank { null },
        leading = {
            EnclaveChooserIconSlot {
                Icon(
                    imageVector = Icons.Filled.Terminal,
                    contentDescription = null,
                    tint = EnclaveThemeAccessor.colors.textPrimary,
                    modifier = Modifier.size(24.dp),
                )
            }
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (environment.status != CacEnvironmentReviewStatusUi.Unknown) {
                    Text(
                        text = statusText,
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                if (selected) EnclaveChooserCheck()
            }
        },
        titleTrailing = {
            if (isJustAdded) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.cac_chooser_just_added),
                    style = EnclaveThemeAccessor.spec.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
            }
        },
        onClick = onClick,
    )
}

@Composable
private fun chatRepoPickerCopy(): GitHubRepoPickerCopy =
    GitHubRepoPickerCopy(
        loading = stringResource(R.string.cac_chooser_repo_loading),
        failed = stringResource(R.string.cac_chooser_repo_failed),
        connectPrompt = stringResource(R.string.cac_chooser_repo_connect),
        connectAction = stringResource(R.string.cac_chooser_repo_connect_action),
        empty = stringResource(R.string.cac_chooser_repo_empty),
        manageApp = stringResource(R.string.cac_chooser_repo_manage),
        retry = stringResource(R.string.cac_chooser_repo_retry),
        choosePrompt = stringResource(R.string.cac_chooser_repo_choose),
        showLoadingSpinner = true,
    )

/**
 * In-chat approval prompt (ENC-814): surfaces above the input bar when a
 * completed CAC session left an environment pending approval. The button
 * deep-links to the workbench review screen; approval happens there.
 */
@Composable
fun CacEnvironmentApprovalPrompt(
    prompt: CacEnvironmentApprovalPromptUiState,
    onGoToApproval: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val resources = androidx.compose.ui.platform.LocalResources.current
    CacEnvironmentApprovalPromptCard(
        state = prompt,
        copy =
            CacEnvironmentApprovalPromptCopy(
                title = stringResource(R.string.workbench_prompt_title),
                body = { name, repo -> resources.getString(R.string.workbench_prompt_body, name, repo) },
                goToApprovalAction = stringResource(R.string.workbench_prompt_action),
            ),
        actions = CacEnvironmentApprovalPromptActions(onGoToApproval = onGoToApproval),
        modifier = modifier.padding(horizontal = 16.dp, vertical = 6.dp),
    )
}
