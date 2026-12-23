package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.util.formatFixed

@Composable
internal fun CustomHeadersPreview(customHeaders: List<CustomHeaderUi>) {
    if (customHeaders.isNotEmpty()) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .enclaveSurface(
                        backgroundColor = EnclaveThemeAccessor.colors.surfaceSunken,
                        borderColor = enclaveBorderColor(),
                    ).padding(12.dp),
        ) {
            customHeaders.take(3).forEach { header ->
                Text(
                    text = "${header.key}: ${header.value}",
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
            if (customHeaders.size > 3) {
                Text(
                    text = "... and ${customHeaders.size - 3} more",
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        }
    }
}

@Composable
internal fun CustomHeadersConfigureRow(onNavigateToCustomHeaders: () -> Unit) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onNavigateToCustomHeaders)
                .padding(vertical = 12.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            modifier = Modifier.size(24.dp),
            imageVector = Icons.Default.Settings,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textMuted,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "Configure",
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        Spacer(modifier = Modifier.weight(1f))
        Icon(
            modifier = Modifier.size(24.dp),
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

@Composable
fun ConfigurationHeader(text: String) {
    Text(
        text = text,
        style = EnclaveThemeAccessor.spec.typography.titleSmall,
        color = EnclaveThemeAccessor.colors.accent,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 8.dp),
    )
}

// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun TuningSlider(
    label: String,
    description: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    enabled: Boolean = true,
) {
    var showDialog by remember { mutableStateOf(false) }
    var textValue by remember(value) { mutableStateOf(value.formatFixed(2)) }

    Column {
        TuningSliderHeader(
            label = label,
            description = description,
            value = value,
            enabled = enabled,
            onValueClick = { showDialog = true },
        )
        TuningSliderControl(value = value, range = range, onValueChange = onValueChange, enabled = enabled)
    }

    if (showDialog) {
        TuningValueDialog(
            tuningValueDialogArgs = TuningValueDialogArgs(
                label = label,
                range = range,
                textValue = textValue,
                onTextValueChange = { textValue = it },
                onDismiss = { showDialog = false },
                onSave = {
                val newValue = textValue.toFloatOrNull()
                if (newValue != null && newValue in range) {
                    onValueChange(newValue)
                    showDialog = false
                }
            },
            ),
        )
    }
}
