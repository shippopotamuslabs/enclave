package com.browntowndev.enclave.feature.chat.components.toolcalls

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.ToolCallStatusUi

@Composable
internal fun ToolCallStatusChip(status: ToolCallStatusUi) {
    val colors = EnclaveThemeAccessor.colors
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
            // Mockup pass (ENC-1197): green "Done" pill at tint alpha of the
            // semantic success role, success role as the label color.
            background = colors.success.copy(alpha = 0.16f)
            foreground = colors.success
            label = "Done"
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
    ToolCallPillChip(
        label = label,
        containerColor = background,
        contentColor = foreground,
        showSpinner = status == ToolCallStatusUi.RUNNING,
    )
}

/** Shared pill chip for the sheet status chip and the summary-row failure chip (ENC-1197). */
@Composable
internal fun ToolCallPillChip(
    label: String,
    containerColor: Color,
    contentColor: Color,
    showSpinner: Boolean = false,
) {
    val shapes = EnclaveThemeAccessor.shapes
    Row(
        modifier =
            Modifier
                .clip(shapes.pillShape)
                .background(containerColor, shapes.pillShape)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showSpinner) {
            EnclaveCircularProgressIndicator(
                modifier = Modifier.size(10.dp),
                color = contentColor,
                strokeWidth = 1.5.dp,
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        Text(
            text = label,
            style = EnclaveThemeAccessor.spec.typography.toolCallChipLabel,
            color = contentColor,
        )
    }
}
