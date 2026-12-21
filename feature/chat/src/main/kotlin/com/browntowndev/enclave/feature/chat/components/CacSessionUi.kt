package com.browntowndev.enclave.feature.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.filteredByChooserQuery
import com.browntowndev.enclave.feature.chat.workbench.WorkbenchStatusText
import com.browntowndev.enclave.feature.chat.workbench.environmentVersionCheckpointSegments
import com.browntowndev.enclave.feature.chat.CacSessionBannerUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptActions
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptCard
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptCopy
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptUiState
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPicker
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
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
        when (banner.phase) {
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

        Spacer(modifier = Modifier.width(12.dp))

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
    onProjectChange: (String) -> Unit,
    onStartClick: () -> Unit,
    onDismiss: () -> Unit,
    repoPickerActions: GitHubRepoPickerActions = GitHubRepoPickerActions(),
    onSearchQueryChange: (String) -> Unit = {},
    onRepoSectionToggled: () -> Unit = {},
    onManualEnvironmentClick: () -> Unit = {},
    onChooserResume: () -> Unit = {},
) {
    // Returning from the GitHub connect browser flow resumes the sheet:
    // silently refresh the picker so Disconnected flips to Ready (ENC-1130).
    RefreshChooserOnResume(onChooserResume)
    EnclaveModalBottomSheet(onDismissRequest = onDismiss) {
        CacSessionChooserContent(
            chooser = chooser,
            onEnvironmentSelected = onEnvironmentSelected,
            onProjectChange = onProjectChange,
            onStartClick = onStartClick,
            repoPickerActions = repoPickerActions,
            onSearchQueryChange = onSearchQueryChange,
            onRepoSectionToggled = onRepoSectionToggled,
            onManualEnvironmentClick = onManualEnvironmentClick,
        )
    }
}

@Composable
internal fun CacSessionChooserContent(
    chooser: CacSessionChooserUiState,
    onEnvironmentSelected: (String) -> Unit,
    onProjectChange: (String) -> Unit,
    onStartClick: () -> Unit,
    repoPickerActions: GitHubRepoPickerActions = GitHubRepoPickerActions(),
    onSearchQueryChange: (String) -> Unit = {},
    onRepoSectionToggled: () -> Unit = {},
    onManualEnvironmentClick: () -> Unit = {},
) {
    val resources = androidx.compose.ui.platform.LocalResources.current
    val filteredEnvironments =
        remember(chooser.environments, chooser.searchQuery) {
            chooser.environments.filteredByChooserQuery(chooser.searchQuery)
        }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.cac_chooser_title),
            style = EnclaveThemeAccessor.spec.typography.titleMedium,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )

        EnclaveSearchField(
            value = chooser.searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = stringResource(R.string.cac_chooser_search),
        )

        ChooserSectionHeader(text = stringResource(R.string.cac_chooser_new_environment))

        if (chooser.repoPicker != GitHubRepoPickerUiState.Hidden) {
            ChooserCreationRow(
                title = stringResource(R.string.cac_chooser_from_github),
                trailing =
                    if (chooser.isRepoSectionExpanded) {
                        Icons.Filled.KeyboardArrowUp
                    } else {
                        Icons.Filled.KeyboardArrowDown
                    },
                onClick = onRepoSectionToggled,
            )
            if (chooser.isRepoSectionExpanded) {
                val picker = chooser.repoPicker
                if (picker is GitHubRepoPickerUiState.Disconnected) {
                    CacChooserConnectView(
                        message = picker.message,
                        onConnect = repoPickerActions.onConnect,
                    )
                } else {
                    GitHubRepoPicker(
                        state = picker,
                        selectedRepository = chooser.project,
                        actions = repoPickerActions,
                        copy = chatRepoPickerCopy(),
                    )
                }
            }
        }

        ChooserCreationRow(
            title = stringResource(R.string.cac_chooser_empty_environment),
            subtitle = stringResource(R.string.cac_chooser_empty_subtitle),
            onClick = onManualEnvironmentClick,
        )

        ChooserSectionHeader(text = stringResource(R.string.cac_chooser_existing_title))

        when {
            chooser.isLoadingEnvironments -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EnclaveCircularProgressIndicator(modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.cac_chooser_loading),
                        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                }
            }
            chooser.environments.isEmpty() -> {
                Text(
                    text =
                        stringResource(
                            if (chooser.envLoadFailed) R.string.cac_chooser_env_load_failed else R.string.cac_chooser_no_environments,
                        ),
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
            filteredEnvironments.isEmpty() -> {
                Text(
                    text = stringResource(R.string.cac_chooser_no_search_results),
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
            else -> {
                filteredEnvironments.forEach { environment ->
                    ChooserEnvironmentRow(
                        environment = environment,
                        selected = environment.name == chooser.selectedEnvironment,
                        statusText = resources.WorkbenchStatusText(environment.status),
                        onClick = { onEnvironmentSelected(environment.name) },
                    )
                }
                if (chooser.envLoadFailed) {
                    Text(
                        text = stringResource(R.string.cac_chooser_env_load_failed),
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                }
            }
        }

        if (chooser.repoPicker == GitHubRepoPickerUiState.Hidden) {
            EnclaveOutlinedTextField(
                value = chooser.project,
                onValueChange = onProjectChange,
                label = { Text(stringResource(R.string.cac_chooser_project)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        EnclavePrimaryButton(
            text = stringResource(R.string.cac_chooser_start),
            onClick = onStartClick,
            enabled =
                !chooser.isLoadingEnvironments &&
                chooser.selectedEnvironment.isNotBlank() &&
                repoPickerAllowsSubmit(chooser.repoPicker, chooser.project),
            modifier = Modifier.fillMaxWidth(),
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
private fun ChooserCreationRow(
    title: String,
    onClick: () -> Unit,
    subtitle: String? = null,
    trailing: ImageVector? = null,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClick = onClick)
                .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            subtitle?.let { text ->
                Text(
                    text = text,
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        }
        trailing?.let { icon ->
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun ChooserEnvironmentRow(
    environment: WorkbenchEnvironmentRowUi,
    selected: Boolean,
    statusText: String,
    onClick: () -> Unit,
) {
    val resources = androidx.compose.ui.platform.LocalResources.current
    val details =
        buildList {
            if (environment.repoSlug.isNotBlank()) add(environment.repoSlug)
            addAll(resources.environmentVersionCheckpointSegments(environment.version, environment.checkpointRef))
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClick = onClick)
                .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = environment.name,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            if (details.isNotEmpty()) {
                Text(
                    text = details.joinToString(" · "),
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        }
        if (environment.status != CacEnvironmentReviewStatusUi.Unknown) {
            Text(
                text = statusText,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        if (selected) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textPrimary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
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
