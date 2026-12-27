package com.browntowndev.enclave.feature.chat.components.toolcalls

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi

/**
 * One quiet row per tool-call wave at its ordinal position (ENC-1197):
 * wrench 18dp + 13sp label + chevron 18dp, min height 36dp, 12dp/8dp
 * padding, 10dp radius, surfaceVariant at 50% alpha. The whole row is a
 * button opening the sheet for its own wave. While the wave runs, a
 * spinner replaces the wrench.
 */
@Composable
internal fun ToolCallSummaryRow(
    row: TranscriptSegmentUi.ToolCallsRow,
    onOpenSheet: (TranscriptSegmentUi.ToolCallsRow) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EnclaveThemeAccessor.colors
    val shapes = EnclaveThemeAccessor.shapes
    Row(
        modifier =
            modifier
                .padding(bottom = 8.dp)
                .clip(shapes.toolCallRowShape)
                .background(colors.surfaceSunken.copy(alpha = 0.5f), shapes.toolCallRowShape)
                .clickable(role = Role.Button) { onOpenSheet(row) }
                .heightIn(min = 36.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (row.isRunning) {
            EnclaveCircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = colors.textMuted,
                strokeWidth = 2.dp,
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Build,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = row.label,
            style = EnclaveThemeAccessor.spec.typography.toolCallRowLabel,
            color = colors.textMuted,
            modifier = Modifier.weight(1f),
        )
        // Mixed waves surface failures on the row (ENC-1197 golden review):
        // chip mirrors the sheet's Failed status chip. All-failed waves
        // already say so in the label. A terminal failure stays visible
        // while a sibling still runs.
        if (row.failedCount > 0 && row.failedCount < row.calls.size) {
            Spacer(modifier = Modifier.width(8.dp))
            ToolCallPillChip(
                label = if (row.failedCount == 1) "1 failed" else "${row.failedCount} failed",
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "Show tool calls",
            tint = colors.textMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}


