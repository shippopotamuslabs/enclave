package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveGroupDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.CacBranchesLoadStateUi
import com.browntowndev.enclave.feature.chat.CacCheckpointsLoadStateUi
import com.browntowndev.enclave.feature.chat.CacChooserModeUi
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.ChooserDrillDownStepArgs
import com.browntowndev.enclave.feature.chat.R

@Composable
internal fun DrillDownLoadingRow(label: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        EnclaveCircularProgressIndicator(modifier = Modifier.size(18.dp))
        Text(
            text = label,
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

@Composable
internal fun DrillDownErrorRetryRow(
    label: String,
    onRetry: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.weight(1f),
        )
        EnclaveTextButton(
            text = stringResource(R.string.cac_chooser_retry),
            onClick = onRetry,
        )
    }
}

@Composable
internal fun DrillDownBadge(
    text: String,
    tint: Color,
) {
    val shape = EnclaveThemeAccessor.shapes.pillShape
    Box(
        modifier =
            Modifier
                .clip(shape)
                .background(tint.copy(alpha = 0.14f), shape)
                .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = EnclaveThemeAccessor.spec.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
internal fun DrillDownFooter(
    args: ChooserDrillDownStepArgs,
    isRestoring: Boolean,
) {
    val detail = args.detail
    EnclaveGroupDivider()
    Text(
        text = drillDownSummaryText(detail),
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        color = EnclaveThemeAccessor.colors.textMuted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    EnclavePrimaryButton(
        text = drillDownCtaText(detail),
        onClick = args.onStartClick,
        enabled = args.chooser.canStart && !isRestoring,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun drillDownSummaryText(detail: CacChooserStepUi.EnvironmentDetail): String {
    val defaultBranch = (detail.branchesState as? CacBranchesLoadStateUi.Loaded)?.defaultBranch
    return when (detail.mode) {
        CacChooserModeUi.FRESH ->
            if (!defaultBranch.isNullOrBlank()) {
                stringResource(
                    R.string.cac_chooser_summary_mode_target,
                    detail.environmentName,
                    stringResource(R.string.cac_chooser_mode_fresh),
                    defaultBranch,
                )
            } else {
                stringResource(R.string.cac_chooser_summary_fresh, detail.environmentName)
            }
        CacChooserModeUi.BRANCH ->
            stringResource(
                R.string.cac_chooser_summary_mode_target,
                detail.environmentName,
                stringResource(R.string.cac_chooser_summary_branch_label),
                detail.selectedBranch.orEmpty(),
            )
        CacChooserModeUi.RESUME -> {
            val branch =
                (detail.checkpointsState as? CacCheckpointsLoadStateUi.Loaded)
                    ?.findCheckpoint(detail.selectedCheckpointId)
                    ?.branch
                    .orEmpty()
            stringResource(
                R.string.cac_chooser_summary_mode_target,
                detail.environmentName,
                stringResource(R.string.cac_chooser_mode_resume),
                branch,
            )
        }
    }
}

@Composable
private fun drillDownCtaText(detail: CacChooserStepUi.EnvironmentDetail): String =
    when (detail.mode) {
        CacChooserModeUi.FRESH -> stringResource(R.string.cac_chooser_start)
        CacChooserModeUi.BRANCH -> {
            val branch = detail.selectedBranch
            if (!branch.isNullOrBlank()) {
                stringResource(R.string.cac_chooser_start_on_branch, branch)
            } else {
                stringResource(R.string.cac_chooser_start)
            }
        }
        CacChooserModeUi.RESUME -> stringResource(R.string.cac_chooser_resume_checkpoint)
    }
