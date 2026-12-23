package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.PersistentTooltip
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDropdownField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorder
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.util.formatFixed
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiReasoningEffortUi
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.core.ui.component.assignment.OpenRouterDataCollectionPolicyUi
import com.browntowndev.enclave.core.ui.component.assignment.OpenRouterProviderSortUi
import com.browntowndev.enclave.core.ui.component.assignment.OpenRouterRoutingConfigurationUi

@Composable
fun OpenRouterRoutingCard(
    routing: OpenRouterRoutingConfigurationUi,
    onRoutingChange: (OpenRouterRoutingConfigurationUi) -> Unit,
    canSelectTargetProvider: Boolean = false,
    onShowProvidersSheet: () -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ConfigurationHeader("OpenRouter Routing")
        OpenRouterRoutingSection(
            routing = routing,
            onRoutingChange = onRoutingChange,
            canSelectTargetProvider = canSelectTargetProvider,
            onShowProvidersSheet = onShowProvidersSheet,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenRouterRoutingSection(
    routing: OpenRouterRoutingConfigurationUi,
    onRoutingChange: (OpenRouterRoutingConfigurationUi) -> Unit,
    canSelectTargetProvider: Boolean = false,
    onShowProvidersSheet: () -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        RoutingTargetProviderField(
            routing = routing,
            canSelectTargetProvider = canSelectTargetProvider,
            onShowProvidersSheet = onShowProvidersSheet,
        )

        RoutingSwitchRow(
            label = "Allow Fallbacks",
            description = routingFallbacksDescription(routing),
            checked = routing.allowFallbacks,
            onCheckedChange = { onRoutingChange(routing.copy(allowFallbacks = it)) },
            enabled = routing.preferredProvider == null,
        )

        RoutingFallbackOptions(routing = routing, onRoutingChange = onRoutingChange)
    }
}

private fun routingFallbacksDescription(routing: OpenRouterRoutingConfigurationUi): String =
    if (routing.preferredProvider != null) {
        "Pinned to a provider — fallbacks disabled to keep the prompt cache warm."
    } else {
        "OpenRouter may fall back to alternate providers when the primary one is unavailable."
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoutingTargetProviderField(
    routing: OpenRouterRoutingConfigurationUi,
    canSelectTargetProvider: Boolean,
    onShowProvidersSheet: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("OpenRouterPreferredProviderBox")
                .then(
                    if (canSelectTargetProvider) {
                        Modifier.clickable(onClick = onShowProvidersSheet)
                    } else {
                        Modifier
                    },
                ),
    ) {
        EnclaveOutlinedTextField(
            value = routing.preferredProvider ?: "Automatic",
            onValueChange = {},
            readOnly = true,
            enabled = false,
            label = { Text("Target Provider") },
            supportingText =
                if (canSelectTargetProvider) {
                    null
                } else {
                    { Text("Select a model before choosing a target provider.") }
                },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = "Select target provider",
                    tint = EnclaveThemeAccessor.colors.textMuted,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoutingFallbackOptions(
    routing: OpenRouterRoutingConfigurationUi,
    onRoutingChange: (OpenRouterRoutingConfigurationUi) -> Unit,
) {
    val showFallbackOptions = routing.preferredProvider == null || routing.allowFallbacks
    if (showFallbackOptions) {
            EnclaveDropdownField(
                label = "Provider Sort",
                selectedOption = routing.providerSort,
                options = OpenRouterProviderSortUi.entries,
                onOptionSelected = { sort ->
                    onRoutingChange(routing.copy(providerSort = sort))
                },
                optionLabel = { it.displayName },
            )

            RoutingSwitchRow(
                label = "Require Parameters",
                description = "Only route to providers that support every parameter in the request.",
                checked = routing.requireParameters,
                onCheckedChange = { onRoutingChange(routing.copy(requireParameters = it)) },
            )

            RoutingSwitchRow(
                label = "Allow Data Collection",
                description = "Allow providers to collect and store prompts and completions.",
                checked = routing.dataCollectionPolicy == OpenRouterDataCollectionPolicyUi.ALLOW,
                onCheckedChange = { allowed ->
                    onRoutingChange(
                        routing.copy(
                            dataCollectionPolicy =
                                if (allowed) {
                                    OpenRouterDataCollectionPolicyUi.ALLOW
                                } else {
                                    OpenRouterDataCollectionPolicyUi.DENY
                                },
                        ),
                    )
                },
            )

            RoutingSwitchRow(
                label = "Zero Data Retention",
                description = "Prefer providers that support zero data retention for this request.",
                checked = routing.zeroDataRetention,
                onCheckedChange = { onRoutingChange(routing.copy(zeroDataRetention = it)) },
            )
        }
}

@Composable
fun RoutingSwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, fontWeight = FontWeight.Medium)
            Spacer(modifier = Modifier.width(4.dp))
            PersistentTooltip(description = description)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

internal data class ReasoningOptionUi(
    val label: String,
    val effort: ApiReasoningEffortUi,
)

internal fun reasoningOptions(policy: ApiReasoningPolicyUi): List<ReasoningOptionUi> =
    policy.supportedEfforts.map { effort ->
        ReasoningOptionUi(
            label = reasoningLabel(effort, policy),
            effort = effort,
        )
    }

internal fun reasoningSelectionLabel(
    effort: ApiReasoningEffortUi?,
    policy: ApiReasoningPolicyUi,
): String = effort?.let { reasoningLabel(it, policy) } ?: ""

private fun reasoningLabel(
    effortUi: ApiReasoningEffortUi,
    policy: ApiReasoningPolicyUi,
): String =
    if (policy.controlStyle == ApiReasoningControlStyleUi.XAI_MULTI_AGENT) {
        if (effortUi == ApiReasoningEffortUi.HIGH || effortUi == ApiReasoningEffortUi.XHIGH) {
            "16 agents"
        } else {
            "4 agents"
        }
    } else {
        effortUi.displayName
    }

@Composable
fun CustomHeadersList(
    customHeaders: List<CustomHeaderUi>,
    onNavigateToCustomHeaders: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = 8.dp).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CustomHeadersPreview(customHeaders = customHeaders)
        CustomHeadersConfigureRow(onNavigateToCustomHeaders = onNavigateToCustomHeaders)
    }
}

@Composable
private fun CustomHeadersPreview(customHeaders: List<CustomHeaderUi>) {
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
private fun CustomHeadersConfigureRow(onNavigateToCustomHeaders: () -> Unit) {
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

@Composable
private fun TuningSliderHeader(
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
private fun TuningSliderControl(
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

private data class TuningValueDialogArgs(
    val label: String,
    val range: ClosedFloatingPointRange<Float>,
    val textValue: String,
    val onTextValueChange: (String) -> Unit,
    val onDismiss: () -> Unit,
    val onSave: () -> Unit,
)

@Composable
private fun TuningValueDialog(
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
