package com.browntowndev.enclave.feature.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ForkRight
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.cac.diffCountsText
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.CacDockChangesUi
import com.browntowndev.enclave.feature.chat.CacDockPullRequestsUi
import com.browntowndev.enclave.feature.chat.CacDockStepsUi
import com.browntowndev.enclave.feature.chat.CacDockStopStateUi
import com.browntowndev.enclave.feature.chat.CacSessionBannerUi
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import com.browntowndev.enclave.feature.chat.R
import com.browntowndev.enclave.feature.chat.isTerminalPhase

/**
 * The CAC session dock (ENC-384 banner, redesigned ENC-1425): identity row
 * plus one horizontally scrollable pill row above the input bar. Rendering
 * only; all state and actions flow through CacSessionCoordinator via
 * ChatUiState. The identity row carries no tap action: no session-details
 * screen exists yet.
 */
@Composable
fun CacSessionBanner(
    banner: CacSessionBannerUi?,
    callbacks: CacSessionBannerCallbacks,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        AnimatedVisibility(
            visible = banner != null,
            enter = fadeIn(),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { -it }),
        ) {
            if (banner != null) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .clip(EnclaveThemeAccessor.shapes.panel)
                            .background(EnclaveThemeAccessor.colors.surfaceSunken)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CacDockIdentity(
                        banner = banner,
                        onStopClick = callbacks.onStopClick,
                        onDismiss = callbacks.onDismiss,
                    )
                    CacDockStopNotice(
                        banner = banner,
                        onRetryClick = callbacks.onStopClick,
                    )
                    CacDockFlowRow(
                        banner = banner,
                        onChangesClick = callbacks.onChangesClick,
                        onStepsClick = callbacks.onStepsClick,
                        onPrClick = callbacks.onPrClick,
                    )
                }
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
private fun CacDockIdentity(
    banner: CacSessionBannerUi,
    onStopClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CacBannerPhaseIcon(phase = banner.phase)

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            if (banner.environment.isNotBlank()) {
                Text(
                    text = banner.environment,
                    style =
                        EnclaveThemeAccessor.spec.typography.bodyMedium
                            .copy(fontWeight = FontWeight.SemiBold),
                    color = EnclaveThemeAccessor.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (banner.project.isNotBlank()) {
                Text(
                    text = banner.project,
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        CacDockPhaseCluster(banner = banner)
        Spacer(modifier = Modifier.width(4.dp))
        CacDockActionButton(
            banner = banner,
            onStopClick = onStopClick,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun CacDockPhaseCluster(banner: CacSessionBannerUi) {
    if (banner.stopState == CacDockStopStateUi.Saving && !banner.phase.isTerminalPhase()) {
        EnclaveCircularProgressIndicator(modifier = Modifier.size(12.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.cac_dock_saving),
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        return
    }
    val dotColor =
        when (banner.phase) {
            CacSessionPhaseUi.STARTING,
            CacSessionPhaseUi.RUNNING,
            -> EnclaveThemeAccessor.colors.accent
            CacSessionPhaseUi.COMPLETE -> EnclaveThemeAccessor.colors.textPrimary
            CacSessionPhaseUi.FAILED -> EnclaveThemeAccessor.colors.error
            else -> EnclaveThemeAccessor.colors.textMuted
        }
    val phaseLabel =
        when (banner.phase) {
            CacSessionPhaseUi.STARTING -> stringResource(R.string.cac_dock_phase_starting)
            CacSessionPhaseUi.RUNNING -> stringResource(R.string.cac_dock_phase_running)
            CacSessionPhaseUi.UNKNOWN -> stringResource(R.string.cac_dock_phase_unknown)
            CacSessionPhaseUi.COMPLETE -> stringResource(R.string.cac_dock_phase_complete)
            CacSessionPhaseUi.FAILED -> stringResource(R.string.cac_dock_phase_failed)
            CacSessionPhaseUi.STOPPED -> stringResource(R.string.cac_dock_phase_stopped)
        }
    Box(
        modifier =
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor),
    )
    Spacer(modifier = Modifier.width(6.dp))
    Text(
        text = phaseLabel,
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        color = EnclaveThemeAccessor.colors.textMuted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun CacDockActionButton(
    banner: CacSessionBannerUi,
    onStopClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!banner.phase.isTerminalPhase()) {
        if (banner.stopState == CacDockStopStateUi.Saving) {
            Box(
                modifier = Modifier.size(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                EnclaveCircularProgressIndicator(modifier = Modifier.size(18.dp))
            }
        } else {
            EnclaveIconButton(
                onClick = onStopClick,
                icon = Icons.Filled.Bookmark,
                contentDescription = stringResource(R.string.cac_dock_stop),
                iconTint = EnclaveThemeAccessor.colors.accent,
                size = 48.dp,
                withShadow = false,
            )
        }
    } else {
        EnclaveIconButton(
            onClick = onDismiss,
            icon = Icons.Filled.Close,
            contentDescription = stringResource(R.string.cac_banner_dismiss),
            iconTint = EnclaveThemeAccessor.colors.textMuted,
            size = 48.dp,
            withShadow = false,
        )
    }
}

@Composable
private fun CacDockPill(
    onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    // 48dp touch target with a shorter visual pill (render proportions):
    // the clickable box enforces the minimum, the inner row draws the pill.
    Box(
        modifier =
            Modifier
                .clip(EnclaveThemeAccessor.shapes.pillShape)
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier =
                Modifier
                    .clip(EnclaveThemeAccessor.shapes.pillShape)
                    .background(EnclaveThemeAccessor.colors.surfaceRaised)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
private fun CacDockChangesPill(
    changes: CacDockChangesUi,
    onClick: () -> Unit,
) {
    val label = stringResource(R.string.cac_dock_changes)
    val text =
        buildAnnotatedString {
            append(label)
            if (changes.additions == 0 && changes.deletions == 0) {
                append(" 0")
            } else {
                append(" ")
                append(
                    diffCountsText(
                        additions = changes.additions,
                        deletions = changes.deletions,
                        additionsColor = EnclaveThemeAccessor.colors.success,
                        deletionsColor = EnclaveThemeAccessor.colors.error,
                    ),
                )
            }
        }
    CacDockPill(onClick = onClick) {
        Text(
            text = text,
            style =
                EnclaveThemeAccessor.spec.typography.bodyMedium
                    .copy(fontWeight = FontWeight.Medium),
            color = EnclaveThemeAccessor.colors.textPrimary,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun CacDockStepsPill(
    steps: CacDockStepsUi,
    onClick: () -> Unit,
) {
    CacDockPill(onClick = onClick) {
        Text(
            text = stringResource(R.string.cac_dock_steps, steps.done, steps.total),
            style =
                EnclaveThemeAccessor.spec.typography.bodyMedium
                    .copy(fontWeight = FontWeight.Medium),
            color = EnclaveThemeAccessor.colors.textPrimary,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun CacDockPrsPill(
    pullRequests: CacDockPullRequestsUi,
    onClick: () -> Unit,
) {
    CacDockPill(onClick = onClick) {
        Text(
            text =
                if (pullRequests.open > 0) {
                    stringResource(R.string.cac_dock_prs_open, pullRequests.total, pullRequests.open)
                } else {
                    stringResource(R.string.cac_dock_prs, pullRequests.total)
                },
            style =
                EnclaveThemeAccessor.spec.typography.bodyMedium
                    .copy(fontWeight = FontWeight.Medium),
            color = EnclaveThemeAccessor.colors.textPrimary,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun CacDockFlowRow(
    banner: CacSessionBannerUi,
    onChangesClick: () -> Unit,
    onStepsClick: () -> Unit,
    onPrClick: () -> Unit,
) {
    val branch = banner.branch
    val changes = banner.changes
    val steps = banner.steps
    val pullRequests = banner.pullRequests
    if (listOf<Any?>(branch, changes, steps, pullRequests).all { it == null }) return
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (branch != null) {
            Icon(
                imageVector = Icons.Filled.ForkRight,
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.accent,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = branch,
                style =
                    EnclaveThemeAccessor.spec.typography.bodyMedium
                        .copy(fontWeight = FontWeight.Medium),
                color = EnclaveThemeAccessor.colors.textPrimary,
                maxLines = 1,
                softWrap = false,
            )
        }
        if (changes != null) {
            CacDockChangesPill(changes = changes, onClick = onChangesClick)
        }
        if (steps != null) {
            CacDockStepsPill(steps = steps, onClick = onStepsClick)
        }
        if (pullRequests != null) {
            CacDockPrsPill(pullRequests = pullRequests, onClick = onPrClick)
        }
    }
}
