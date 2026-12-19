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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveFilterChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.CacSessionBannerUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import com.browntowndev.enclave.feature.chat.RepoPickerUiState
import com.browntowndev.enclave.feature.chat.R

/**
 * CAC remote-session chat surfaces (ENC-384): the Remote Session chip and
 * persistent session banner that ride above the input bar, plus the
 * session chooser sheet. Rendering only; all state and actions flow
 * through CacSessionCoordinator via ChatUiState.
 */
@Composable
fun CacRemoteSessionChip(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.padding(start = 16.dp, top = 8.dp)) {
        EnclaveFilterChip(
            label = stringResource(R.string.cac_remote_session_chip),
            selected = false,
            onClick = onClick,
        )
    }
}

@Composable
fun CacSessionBanner(
    banner: CacSessionBannerUi?,
    onStopClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        AnimatedVisibility(
            visible = banner != null,
            enter = fadeIn(),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { -it }),
        ) {
            if (banner != null) {
                CacSessionBannerContent(banner = banner, onStopClick = onStopClick, onDismiss = onDismiss)
            }
        }
    }
}

@Composable
internal fun CacSessionBannerContent(
    banner: CacSessionBannerUi,
    onStopClick: () -> Unit,
    onDismiss: () -> Unit,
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

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CacSessionChooserBottomSheet(
    chooser: CacSessionChooserUiState,
    onEnvironmentSelected: (String) -> Unit,
    onProjectChange: (String) -> Unit,
    onStartClick: () -> Unit,
    onDismiss: () -> Unit,
    onRepositorySelected: (String) -> Unit = {},
    onRepoRetry: () -> Unit = {},
    onRepoConnect: () -> Unit = {},
    onRepoOpenInstallations: () -> Unit = {},
) {
    EnclaveModalBottomSheet(onDismissRequest = onDismiss) {
        CacSessionChooserContent(
            chooser = chooser,
            onEnvironmentSelected = onEnvironmentSelected,
            onProjectChange = onProjectChange,
            onStartClick = onStartClick,
            onRepositorySelected = onRepositorySelected,
            onRepoRetry = onRepoRetry,
            onRepoConnect = onRepoConnect,
            onRepoOpenInstallations = onRepoOpenInstallations,
        )
    }
}

@Composable
internal fun CacSessionChooserContent(
    chooser: CacSessionChooserUiState,
    onEnvironmentSelected: (String) -> Unit,
    onProjectChange: (String) -> Unit,
    onStartClick: () -> Unit,
    onRepositorySelected: (String) -> Unit = {},
    onRepoRetry: () -> Unit = {},
    onRepoConnect: () -> Unit = {},
    onRepoOpenInstallations: () -> Unit = {},
) {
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

        Text(
            text = stringResource(R.string.cac_chooser_environment),
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )

        if (chooser.isLoadingEnvironments) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EnclaveCircularProgressIndicator(modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.cac_chooser_loading),
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        } else if (chooser.environments.isEmpty()) {
            Text(
                text =
                    stringResource(
                        if (chooser.envLoadFailed) R.string.cac_chooser_env_load_failed else R.string.cac_chooser_no_environments,
                    ),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        } else {
            chooser.environments.forEach { environment ->
                val selected = environment == chooser.selectedEnvironment
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { onEnvironmentSelected(environment) }
                            .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = environment,
                        modifier = Modifier.weight(1f),
                        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                        color = EnclaveThemeAccessor.colors.textPrimary,
                    )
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
            if (chooser.envLoadFailed) {
                Text(
                    text = stringResource(R.string.cac_chooser_env_load_failed),
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        }

        // ENC-1024: signed-in users pick a GitHub repository; local-only (Hidden) keeps free text.
        when (val picker = chooser.repoPicker) {
            RepoPickerUiState.Hidden ->
                EnclaveOutlinedTextField(
                    value = chooser.project,
                    onValueChange = onProjectChange,
                    label = { Text(stringResource(R.string.cac_chooser_project)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            RepoPickerUiState.Loading ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EnclaveCircularProgressIndicator(modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    RepoPickerText(R.string.cac_chooser_repo_loading)
                }
            RepoPickerUiState.Failed ->
                RepoPickerNote(R.string.cac_chooser_repo_failed, R.string.cac_chooser_repo_retry, onRepoRetry)
            RepoPickerUiState.Disconnected ->
                RepoPickerNote(R.string.cac_chooser_repo_connect, R.string.cac_chooser_repo_connect_action, onRepoConnect)
            RepoPickerUiState.Empty -> {
                RepoPickerText(R.string.cac_chooser_repo_empty)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EnclaveTextButton(text = stringResource(R.string.cac_chooser_repo_retry), onClick = onRepoRetry)
                    EnclaveTextButton(text = stringResource(R.string.cac_chooser_repo_manage), onClick = onRepoOpenInstallations)
                }
            }
            is RepoPickerUiState.Ready -> {
                picker.repositories.forEach { repository ->
                    val rowMod =
                        Modifier.fillMaxWidth().clickable { onRepositorySelected(repository) }.padding(vertical = 10.dp)
                    Row(modifier = rowMod, verticalAlignment = Alignment.CenterVertically) {
                        val textStyle = EnclaveThemeAccessor.spec.typography.bodyMedium
                        Text(text = repository, modifier = Modifier.weight(1f), style = textStyle,
                            color = EnclaveThemeAccessor.colors.textPrimary)
                        if (repository == chooser.project) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null,
                                tint = EnclaveThemeAccessor.colors.textPrimary, modifier = Modifier.size(20.dp))
                        }
                    }
                }
                if (chooser.project.isBlank()) RepoPickerText(R.string.cac_chooser_repo_choose, small = true)
            }
        }

        EnclavePrimaryButton(
            text = stringResource(R.string.cac_chooser_start),
            onClick = onStartClick,
            enabled =
                !chooser.isLoadingEnvironments &&
                chooser.selectedEnvironment.isNotBlank() &&
                (chooser.repoPicker == RepoPickerUiState.Hidden || chooser.project.isNotBlank()),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun RepoPickerText(textRes: Int, small: Boolean = false) {
    val style = if (small) EnclaveThemeAccessor.spec.typography.bodySmall else EnclaveThemeAccessor.spec.typography.bodyMedium
    Text(text = stringResource(textRes), style = style, color = EnclaveThemeAccessor.colors.textMuted)
}

@Composable
private fun RepoPickerNote(textRes: Int, actionRes: Int, onAction: () -> Unit) {
    RepoPickerText(textRes)
    EnclaveTextButton(text = stringResource(actionRes), onClick = onAction)
}
