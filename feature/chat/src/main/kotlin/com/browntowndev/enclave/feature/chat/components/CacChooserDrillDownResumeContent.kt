package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBadge
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveGroupDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.CacCheckpointBranchGroupUi
import com.browntowndev.enclave.feature.chat.CacCheckpointItemUi
import com.browntowndev.enclave.feature.chat.CacCheckpointsLoadStateUi
import com.browntowndev.enclave.feature.chat.CacChooserDrillDownActions
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.CacRestoreStateUi
import com.browntowndev.enclave.feature.chat.R

@Composable
internal fun DrillDownResumeContent(
    detail: CacChooserStepUi.EnvironmentDetail,
    actions: CacChooserDrillDownActions,
) {
    when (val state = detail.checkpointsState) {
        CacCheckpointsLoadStateUi.Idle, CacCheckpointsLoadStateUi.Loading ->
            DrillDownLoadingRow(stringResource(R.string.cac_chooser_checkpoints_loading))
        CacCheckpointsLoadStateUi.Failed ->
            DrillDownErrorRetryRow(stringResource(R.string.cac_chooser_checkpoints_failed), actions.onRetryCheckpointsLoad)
        is CacCheckpointsLoadStateUi.Loaded -> {
            if (state.groups.isEmpty()) {
                Text(
                    text = stringResource(R.string.cac_chooser_checkpoints_empty),
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
                return
            }
            if (!state.hasAnyActive && state.hasAnyExpired) {
                DrillDownWarningCallout(stringResource(R.string.cac_chooser_checkpoints_all_expired))
            }
            val selectedItem = state.findCheckpoint(detail.selectedCheckpointId)
            if (selectedItem?.isUpstreamDeleted == true) {
                DrillDownWarningCallout(
                    stringResource(R.string.cac_chooser_upstream_deleted_callout, selectedItem.branch),
                )
            }
            state.groups.forEach { group ->
                DrillDownCheckpointGroup(
                    group = group,
                    selectedCheckpointId = detail.selectedCheckpointId,
                    onCheckpointSelected = actions.onCheckpointSelected,
                )
            }
        }
    }
}

@Composable
private fun DrillDownWarningCallout(text: String) {
    val warning = EnclaveThemeAccessor.colors.warning
    val shape = EnclaveThemeAccessor.shapes.panel
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(warning.copy(alpha = 0.12f), shape)
                .border(1.dp, warning.copy(alpha = 0.5f), shape)
                .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = warning,
        )
    }
}

@Composable
private fun DrillDownCheckpointGroup(
    group: CacCheckpointBranchGroupUi,
    selectedCheckpointId: String?,
    onCheckpointSelected: (String) -> Unit,
) {
    val colors = EnclaveThemeAccessor.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = group.branch,
                style = EnclaveThemeAccessor.spec.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            when {
                group.isUpstreamDeleted ->
                    EnclaveBadge(
                        label = stringResource(R.string.cac_chooser_checkpoint_upstream_deleted),
                        containerColor = colors.warning.copy(alpha = 0.14f),
                        contentColor = colors.warning,
                        shape = EnclaveThemeAccessor.shapes.pillShape,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        maxLines = 1,
                    )
                group.allExpired ->
                    EnclaveBadge(
                        label = stringResource(R.string.cac_chooser_checkpoint_all_expired_group),
                        containerColor = colors.textMuted.copy(alpha = 0.14f),
                        contentColor = colors.textMuted,
                        shape = EnclaveThemeAccessor.shapes.pillShape,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        maxLines = 1,
                    )
                else ->
                    Text(
                        text = stringResource(R.string.cac_chooser_checkpoint_saved_count, group.checkpoints.size),
                        style = EnclaveThemeAccessor.spec.typography.labelSmall,
                        color = colors.textMuted,
                    )
            }
        }
        group.checkpoints.forEach { checkpoint ->
            DrillDownCheckpointRow(
                checkpoint = checkpoint,
                selected = checkpoint.checkpointId == selectedCheckpointId,
                onClick = { onCheckpointSelected(checkpoint.checkpointId) },
            )
        }
    }
}

@Composable
private fun DrillDownCheckpointRow(
    checkpoint: CacCheckpointItemUi,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = EnclaveThemeAccessor.colors
    DrillDownSelectableRow(
        selected = selected,
        enabled = !checkpoint.isExpired,
        onClick = onClick,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = checkpoint.title,
            style = EnclaveThemeAccessor.spec.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = checkpoint.takenAtLabel,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        CheckpointBadgeRow(checkpoint)
    }
}

@Composable
private fun CheckpointBadgeRow(checkpoint: CacCheckpointItemUi) {
    val colors = EnclaveThemeAccessor.colors
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (checkpoint.dirtyAtCapture) {
            EnclaveBadge(
                label = stringResource(R.string.cac_chooser_checkpoint_dirty),
                containerColor = colors.warning.copy(alpha = 0.14f),
                contentColor = colors.warning,
                shape = EnclaveThemeAccessor.shapes.pillShape,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                maxLines = 1,
            )
        } else {
            EnclaveBadge(
                label = stringResource(R.string.cac_chooser_checkpoint_clean),
                containerColor = colors.success.copy(alpha = 0.14f),
                contentColor = colors.success,
                shape = EnclaveThemeAccessor.shapes.pillShape,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                maxLines = 1,
            )
        }
        if (checkpoint.isExpired) {
            EnclaveBadge(
                label = stringResource(R.string.cac_chooser_checkpoint_expired),
                containerColor = colors.textMuted.copy(alpha = 0.14f),
                contentColor = colors.textMuted,
                shape = EnclaveThemeAccessor.shapes.pillShape,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                maxLines = 1,
            )
        } else {
            EnclaveBadge(
                label = stringResource(R.string.cac_chooser_checkpoint_expires_in, checkpoint.daysUntilExpiry),
                containerColor = colors.textMuted.copy(alpha = 0.14f),
                contentColor = colors.textMuted,
                shape = EnclaveThemeAccessor.shapes.pillShape,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                maxLines = 1,
            )
        }
        if (checkpoint.isUpstreamDeleted) {
            EnclaveBadge(
                label = stringResource(R.string.cac_chooser_checkpoint_local_branch_kept),
                containerColor = colors.warning.copy(alpha = 0.14f),
                contentColor = colors.warning,
                shape = EnclaveThemeAccessor.shapes.pillShape,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun DrillDownRestoringState() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EnclaveCircularProgressIndicator(modifier = Modifier.size(28.dp))
        Text(
            text = stringResource(R.string.cac_chooser_restoring),
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

@Composable
internal fun DrillDownRestoreFailedView(
    environmentName: String,
    failure: CacRestoreStateUi.Failed,
    onBackClick: () -> Unit,
    onRetryClick: () -> Unit,
) {
    val colors = EnclaveThemeAccessor.colors
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(48.dp)
                    .clip(EnclaveThemeAccessor.shapes.panel)
                    .background(colors.error.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = colors.error,
                modifier = Modifier.size(24.dp),
            )
        }
        Text(
            text = stringResource(R.string.cac_chooser_restore_failed_title),
            style = EnclaveThemeAccessor.spec.typography.titleMedium,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "${failure.errorCode}: ${failure.detail}",
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = colors.error,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.cac_chooser_restore_no_fallback_body),
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = colors.textMuted,
            textAlign = TextAlign.Center,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        ) {
            EnclaveTextButton(text = stringResource(R.string.cac_chooser_restore_back), onClick = onBackClick)
            EnclavePrimaryButton(text = stringResource(R.string.cac_chooser_restore_retry), onClick = onRetryClick)
        }
    }
    DrillDownRestoreFailedFooter(environmentName)
}

@Composable
private fun DrillDownRestoreFailedFooter(environmentName: String) {
    val colors = EnclaveThemeAccessor.colors
    EnclaveGroupDivider()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = stringResource(R.string.cac_chooser_summary_resume_error, environmentName),
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        EnclaveBadge(
            label = stringResource(R.string.cac_chooser_restore_no_fallback_badge),
            containerColor = colors.warning.copy(alpha = 0.14f),
            contentColor = colors.warning,
            shape = EnclaveThemeAccessor.shapes.pillShape,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            maxLines = 1,
        )
    }
}
