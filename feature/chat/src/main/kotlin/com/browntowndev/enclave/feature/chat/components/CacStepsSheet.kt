package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.CacStepKindUi
import com.browntowndev.enclave.feature.chat.CacStepRowUi
import com.browntowndev.enclave.feature.chat.CacStepsSheetUiState
import com.browntowndev.enclave.feature.chat.R

/**
 * Steps bottom sheet (ENC-1426): the full current-branch todo list behind
 * the dock Steps pill. Rendering only; rows and kinds are derived once by
 * CacSessionCoordinator, so this file holds no status logic.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CacStepsBottomSheet(
    steps: CacStepsSheetUiState,
    onDismiss: () -> Unit,
) {
    EnclaveModalBottomSheet(onDismissRequest = onDismiss) {
        CacStepsSheetContent(steps = steps)
    }
}

@Composable
internal fun CacStepsSheetContent(
    steps: CacStepsSheetUiState,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text =
                steps.branch?.let { branch ->
                    stringResource(R.string.cac_steps_sheet_title_with_branch, branch)
                } ?: stringResource(R.string.cac_steps_sheet_title),
            style =
                EnclaveThemeAccessor.spec.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = EnclaveThemeAccessor.colors.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.cac_steps_sheet_subtitle, steps.done, steps.total),
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (steps.total > 0) {
            Spacer(modifier = Modifier.height(12.dp))
            CacStepsProgress(done = steps.done, total = steps.total)
        }
        Spacer(modifier = Modifier.height(8.dp))
        if (steps.rows.isEmpty()) {
            Text(
                text = stringResource(R.string.cac_steps_sheet_empty),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        } else {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp)
                        .verticalScroll(rememberScrollState()),
            ) {
                steps.rows.forEachIndexed { index, row ->
                    CacStepRow(row = row)
                    if (index < steps.rows.lastIndex) {
                        EnclaveDivider(color = EnclaveThemeAccessor.colors.borderSubtle)
                    }
                }
            }
        }
    }
}

@Composable
private fun CacStepsProgress(
    done: Int,
    total: Int,
    modifier: Modifier = Modifier,
) {
    val fraction = done.toFloat() / total.toFloat()
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(EnclaveThemeAccessor.shapes.pillShape)
                .background(EnclaveThemeAccessor.colors.borderSubtle)
                .semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) },
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .background(EnclaveThemeAccessor.colors.accent),
        )
    }
}

@Composable
private fun CacStepRow(row: CacStepRowUi) {
    val statusDescription =
        when (row.kind) {
            CacStepKindUi.DONE -> stringResource(R.string.cac_steps_sheet_status_done)
            CacStepKindUi.IN_PROGRESS -> stringResource(R.string.cac_steps_sheet_status_in_progress)
            CacStepKindUi.PENDING -> stringResource(R.string.cac_steps_sheet_status_pending)
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .padding(vertical = 12.dp)
                .semantics(mergeDescendants = true) { stateDescription = statusDescription },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CacStepMarker(kind = row.kind)
        Spacer(modifier = Modifier.width(12.dp))
        val textColor =
            if (row.kind == CacStepKindUi.IN_PROGRESS) {
                EnclaveThemeAccessor.colors.textPrimary
            } else {
                EnclaveThemeAccessor.colors.textMuted
            }
        val fontWeight =
            if (row.kind == CacStepKindUi.IN_PROGRESS) FontWeight.SemiBold else FontWeight.Normal
        val textDecoration =
            if (row.kind == CacStepKindUi.DONE) TextDecoration.LineThrough else TextDecoration.None
        Text(
            text = row.text,
            style =
                EnclaveThemeAccessor.spec.typography.bodyLarge.copy(
                    fontWeight = fontWeight,
                    textDecoration = textDecoration,
                ),
            color = textColor,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CacStepMarker(kind: CacStepKindUi) {
    when (kind) {
        CacStepKindUi.DONE ->
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.size(24.dp),
            )
        CacStepKindUi.IN_PROGRESS ->
            Box(
                modifier =
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(EnclaveThemeAccessor.colors.accent),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(EnclaveThemeAccessor.colors.onAccent),
                )
            }
        CacStepKindUi.PENDING ->
            Box(
                modifier =
                    Modifier
                        .size(24.dp)
                        .border(1.5.dp, EnclaveThemeAccessor.colors.textMuted, CircleShape),
            )
    }
}
