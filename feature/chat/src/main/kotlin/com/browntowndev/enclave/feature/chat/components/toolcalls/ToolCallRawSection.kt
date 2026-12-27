package com.browntowndev.enclave.feature.chat.components.toolcalls

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.ToolCallCardUi
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.feature.chat.ToolCallStatusUi

@Composable
internal fun ToolCallRawSection(
    card: ToolCallCardUi,
    initiallyOpen: Boolean,
) {
    val colors = EnclaveThemeAccessor.colors
    val typography = EnclaveThemeAccessor.spec.typography
    var isOpen by remember(card.callId) { mutableStateOf(initiallyOpen) }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable { isOpen = !isOpen }
                .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Raw call",
            style = typography.labelMedium,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = if (isOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = if (isOpen) "Hide raw call" else "Show raw call",
            tint = colors.textMuted,
            modifier = Modifier.size(18.dp),
        )
    }
    if (isOpen) {
        Text(
            text = "ARGUMENTS",
            style = typography.toolCallFieldLabel,
            color = colors.textMuted,
        )
        Spacer(modifier = Modifier.height(4.dp))
        ToolCallRawBlock(text = card.argumentsJson, truncated = card.argumentsTruncated)
        card.resultJson?.let { result ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "RESULT",
                style = typography.toolCallFieldLabel,
                color = colors.textMuted,
            )
            Spacer(modifier = Modifier.height(4.dp))
            ToolCallRawBlock(text = result, truncated = card.resultTruncated)
        }
    }
}

@Composable
internal fun ToolCallRawBlock(
    text: String,
    truncated: Boolean,
) {
    val colors = EnclaveThemeAccessor.colors
    val shapes = EnclaveThemeAccessor.shapes
    val typography = EnclaveThemeAccessor.spec.typography
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 160.dp)
                    .clip(RoundedCornerShape(shapes.smallCorner))
                    .background(colors.surfaceSunken, RoundedCornerShape(shapes.smallCorner))
                    .verticalScroll(rememberScrollState())
                    .padding(10.dp),
        ) {
            Text(
                text = text,
                style = typography.toolCallRawText,
                color = colors.textPrimary,
            )
        }
        if (truncated) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Truncated",
                style = typography.labelSmall,
                color = colors.textMuted,
            )
        }
    }
}


@Composable
internal fun ToolCallStatusChip(status: ToolCallStatusUi) {
    val colors = EnclaveThemeAccessor.colors
    val shapes = EnclaveThemeAccessor.shapes
    val background: Color
    val foreground: Color
    val label: String
    when (status) {
        ToolCallStatusUi.RUNNING -> {
            background = colors.accent
            foreground = colors.onAccent
            label = "Running"
        }
        ToolCallStatusUi.COMPLETED -> {
            background = colors.surfaceSunken
            foreground = colors.textPrimary
            label = "Completed"
        }
        ToolCallStatusUi.FAILED -> {
            background = MaterialTheme.colorScheme.errorContainer
            foreground = MaterialTheme.colorScheme.onErrorContainer
            label = "Failed"
        }
        ToolCallStatusUi.CANCELLED -> {
            background = colors.surfaceSunken
            foreground = colors.textMuted
            label = "Cancelled"
        }
        ToolCallStatusUi.INTERRUPTED -> {
            background = colors.surfaceSunken
            foreground = colors.textMuted
            label = "Interrupted"
        }
    }
    Row(
        modifier =
            Modifier
                .clip(shapes.pillShape)
                .background(background, shapes.pillShape)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (status == ToolCallStatusUi.RUNNING) {
            EnclaveCircularProgressIndicator(
                modifier = Modifier.size(10.dp),
                color = foreground,
                strokeWidth = 1.5.dp,
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        Text(
            text = label,
            style = EnclaveThemeAccessor.spec.typography.toolCallChipLabel,
            color = foreground,
        )
    }
}
