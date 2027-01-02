package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.CacDockStopStateUi
import com.browntowndev.enclave.feature.chat.CacSessionBannerUi
import com.browntowndev.enclave.feature.chat.R
import com.browntowndev.enclave.feature.chat.isTerminalPhase

/**
 * Inline status row for checkpoint-stop outcomes on the CAC session dock
 * (ENC-1492): failed save notice with retry while the sprite stays running,
 * and saved checkpoint summary (branch + date) on the stopped dock.
 */
@Composable
internal fun CacDockStopNotice(
    banner: CacSessionBannerUi,
    onRetryClick: () -> Unit,
) {
    when (val stopState = banner.stopState) {
        CacDockStopStateUi.Failed ->
            if (!banner.phase.isTerminalPhase()) {
                CacDockSaveFailedRow(onRetryClick = onRetryClick)
            }
        is CacDockStopStateUi.Saved -> CacDockSavedRow(stopState = stopState)
        CacDockStopStateUi.Idle,
        CacDockStopStateUi.Saving,
        -> Unit
    }
}

@Composable
private fun CacDockSaveFailedRow(onRetryClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.cac_dock_save_failed),
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.error,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier =
                Modifier
                    .clip(EnclaveThemeAccessor.shapes.pillShape)
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clickable(role = Role.Button, onClick = onRetryClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.cac_dock_save_retry),
                style =
                    EnclaveThemeAccessor.spec.typography.bodySmall
                        .copy(fontWeight = FontWeight.SemiBold),
                color = EnclaveThemeAccessor.colors.accent,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CacDockSavedRow(stopState: CacDockStopStateUi.Saved) {
    val summary =
        if (!stopState.branch.isNullOrBlank()) {
            stringResource(R.string.cac_dock_saved_branch_date, stopState.branch, stopState.dateLabel)
        } else {
            stringResource(R.string.cac_dock_saved_date, stopState.dateLabel)
        }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.BookmarkAdded,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.accent,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = summary,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
