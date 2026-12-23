package com.browntowndev.enclave.feature.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.CacSessionBannerUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.feature.chat.R

/**
 * CAC remote-session chat surfaces (ENC-384): the persistent session banner
 * that rides above the input bar and the session chooser sheet. Rendering only;
 * all state and actions flow through CacSessionCoordinator via ChatUiState.
 */
// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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

// ENC-943 (LongParameterList, 12 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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
