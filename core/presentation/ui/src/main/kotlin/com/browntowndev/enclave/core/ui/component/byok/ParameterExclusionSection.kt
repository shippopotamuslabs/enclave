package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveFilterChip
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ParameterExclusionSection(
    parameterSupport: ApiModelParameterSupportUi,
    config: ApiModelConfigUi,
    onConfigChange: (ApiModelConfigUi) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ConfigurationHeader("Advanced: Exclude Parameters")
        Text(
            text =
                "If a provider rejects specific parameters (like o1/o3 and temperature), " +
                    "you can explicitly exclude them from the API request here.",
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        androidx.compose.foundation.layout.FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ParameterExclusionChips(parameterSupport = parameterSupport, config = config, onConfigChange = onConfigChange)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun androidx.compose.foundation.layout.FlowRowScope.ParameterExclusionChips(
    parameterSupport: ApiModelParameterSupportUi,
    config: ApiModelConfigUi,
    onConfigChange: (ApiModelConfigUi) -> Unit,
) {
            if (parameterSupport.supportsMaxTokens) {
                ParameterExclusionChip(
                    label = "Max Tokens",
                    selected = config.maxTokensDisabled,
                    onSelectedChange = { onConfigChange(config.copy(maxTokensDisabled = it)) },
                )
            }
            if (parameterSupport.supportsTemperature) {
                ParameterExclusionChip(
                    label = "Temperature",
                    selected = config.temperatureDisabled,
                    onSelectedChange = { onConfigChange(config.copy(temperatureDisabled = it)) },
                )
            }
            if (parameterSupport.supportsTopP) {
                ParameterExclusionChip(
                    label = "Top P",
                    selected = config.topPDisabled,
                    onSelectedChange = { onConfigChange(config.copy(topPDisabled = it)) },
                )
            }
            if (parameterSupport.supportsTopK) {
                ParameterExclusionChip(
                    label = "Top K",
                    selected = config.topKDisabled,
                    onSelectedChange = { onConfigChange(config.copy(topKDisabled = it)) },
                )
            }
            if (parameterSupport.supportsMinP) {
                ParameterExclusionChip(
                    label = "Min P",
                    selected = config.minPDisabled,
                    onSelectedChange = { onConfigChange(config.copy(minPDisabled = it)) },
                )
            }
            if (parameterSupport.supportsFrequencyPenalty) {
                ParameterExclusionChip(
                    label = "Freq. Penalty",
                    selected = config.frequencyPenaltyDisabled,
                    onSelectedChange = { onConfigChange(config.copy(frequencyPenaltyDisabled = it)) },
                )
            }
            if (parameterSupport.supportsPresencePenalty) {
                ParameterExclusionChip(
                    label = "Pres. Penalty",
                    selected = config.presencePenaltyDisabled,
                    onSelectedChange = { onConfigChange(config.copy(presencePenaltyDisabled = it)) },
                )
            }
}

@Composable
private fun ParameterExclusionChip(
    label: String,
    selected: Boolean,
    onSelectedChange: (Boolean) -> Unit,
) {
    EnclaveFilterChip(
        label = label,
        selected = selected,
        onClick = { onSelectedChange(!selected) },
        showClearIconWhenSelected = true,
    )
}
