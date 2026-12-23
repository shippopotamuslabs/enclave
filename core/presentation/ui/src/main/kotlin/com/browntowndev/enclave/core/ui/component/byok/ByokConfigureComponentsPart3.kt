package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.PersistentTooltip
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorder
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.util.formatFixed

@Composable
internal fun TuningSliderHeader(
    label: String,
    description: String,
    value: Float,
    enabled: Boolean,
    onValueClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = EnclaveThemeAccessor.spec.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Spacer(modifier = Modifier.width(4.dp))
            PersistentTooltip(description = description)
        }
        Text(
            text = value.formatFixed(2),
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.accent,
            modifier = Modifier.clickable(enabled = enabled, onClick = onValueClick),
        )
    }
}

@Composable
internal fun TuningSliderControl(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    enabled: Boolean,
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = range,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        colors =
            androidx.compose.material3.SliderDefaults.colors(
                thumbColor = EnclaveThemeAccessor.colors.accent,
                activeTrackColor = EnclaveThemeAccessor.colors.accent,
                inactiveTrackColor = EnclaveThemeAccessor.colors.surfaceSunken,
                disabledThumbColor = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.38f),
                disabledActiveTrackColor = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.38f),
                disabledInactiveTrackColor = EnclaveThemeAccessor.colors.surfaceSunken.copy(alpha = 0.38f),
            ),
    )
}

internal data class TuningValueDialogArgs(
    val label: String,
    val range: ClosedFloatingPointRange<Float>,
    val textValue: String,
    val onTextValueChange: (String) -> Unit,
    val onDismiss: () -> Unit,
    val onSave: () -> Unit,
)

@Composable
internal fun TuningValueDialog(
    tuningValueDialogArgs: TuningValueDialogArgs,
) {
    EnclaveAlertDialog(
        onDismissRequest = tuningValueDialogArgs.onDismiss,
        modifier = Modifier.enclaveBorder(color = enclaveBorderColor(), shape = EnclaveThemeAccessor.shapes.panel),
        title = { Text("Edit ${tuningValueDialogArgs.label}") },
        text = {
            Column {
                Text(
                    text =
                        "Enter a value between ${tuningValueDialogArgs.range
                            
                            
                            .start
                            
                            
                            .formatFixed(2)} and ${tuningValueDialogArgs
                            .range
                            .endInclusive.formatFixed(2)}",
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                EnclaveOutlinedTextField(
                    value = tuningValueDialogArgs.textValue,
                    onValueChange = tuningValueDialogArgs.onTextValueChange,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EnclaveSecondaryButton(
                    text = "Cancel",
                    onClick = tuningValueDialogArgs.onDismiss,
                    modifier = Modifier.weight(1f),
                )
                EnclavePrimaryButton(
                    text = "Save",
                    onClick = tuningValueDialogArgs.onSave,
                    modifier = Modifier.weight(1f),
                )
            }
        },
    )
}

@Preview(showBackground = true, name = "BYOK - Custom Headers List Only")
@Composable
fun PreviewByokCustomHeadersList() {
    EnclaveTheme {
        val headers =
            listOf(
                CustomHeaderUi("X-Custom-Header-1", "Value 1"),
                CustomHeaderUi("X-Custom-Header-2", "Value 2"),
                CustomHeaderUi("X-Custom-Header-3", "Value 3"),
                CustomHeaderUi("X-Custom-Header-4", "Value 4"),
            )
        Column(
            modifier =
                Modifier
                    .padding(16.dp)
                    .enclaveSurface(
                        backgroundColor = EnclaveThemeAccessor.colors.surfaceBase,
                        borderColor = enclaveBorderColor(),
                    ),
        ) {
            CustomHeadersList(
                customHeaders = headers,
                onNavigateToCustomHeaders = {},
            )
        }
    }
}

// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun PresetModelAndVisionSection(
    config: ApiModelConfigUi,
    selectedModelMetadata: DiscoveredApiModelUi?,
    discovery: ApiModelDiscoveryUiState,
    canFetchModels: Boolean,
    onConfigChange: (ApiModelConfigUi) -> Unit,
    callbacks: ModelDiscoveryFieldCallbacks,
) {
    val discoveredVisionCapability = selectedModelMetadata?.isMultimodal
    ModelSelectionField(
        config = config,
        discovery = discovery,
        canFetchModels = canFetchModels,
        onConfigChange = onConfigChange,
        callbacks = callbacks,
    )
    VisionCapabilitySwitch(
        discoveredVisionCapability = discoveredVisionCapability,
        config = config,
        onConfigChange = onConfigChange,
    )
}
