package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.PersistentTooltip
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TuningConfiguration(
    parameterSupport: ApiModelParameterSupportUi,
    config: ApiModelConfigUi,
    onConfigChange: (ApiModelConfigUi) -> Unit,
) {
    val reasoningPolicy = parameterSupport.reasoningPolicy
    var reasoningDropdownExpanded by remember(config.reasoningEffort, reasoningPolicy) { mutableStateOf(false) }

    if (parameterSupport.supportsTopK) {
        EnclaveOutlinedTextField(
            value = config.topK,
            onValueChange = { onConfigChange(config.copy(topK = it)) },
            enabled = !config.topKDisabled,
            label = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Top K")
                    Spacer(modifier = Modifier.width(4.dp))
                    PersistentTooltip(description = "Limits the next token choice to the K most likely tokens.")
                }
            },
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        )
    }

    if (parameterSupport.supportsReasoningEffort) {
        ExposedDropdownMenuBox(
            expanded = reasoningDropdownExpanded,
            onExpandedChange = { reasoningDropdownExpanded = it },
            modifier = Modifier.fillMaxWidth(),
        ) {
            EnclaveOutlinedTextField(
                value = reasoningSelectionLabel(config.reasoningEffort, reasoningPolicy),
                onValueChange = {},
                readOnly = true,
                label = {
                    Text(if (reasoningPolicy.controlStyle == ApiReasoningControlStyleUi.XAI_MULTI_AGENT) "Agent Count" else "Reasoning")
                },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = reasoningDropdownExpanded) },
                modifier =
                    Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                placeholder = {
                    Text(
                        if (reasoningPolicy.controlStyle == ApiReasoningControlStyleUi.XAI_MULTI_AGENT) {
                            "Select agent count"
                        } else {
                            "Select reasoning level"
                        },
                    )
                },
            )
            ExposedDropdownMenu(
                expanded = reasoningDropdownExpanded,
                onDismissRequest = { reasoningDropdownExpanded = false },
                modifier = Modifier.enclaveMenuSurface(),
            ) {
                reasoningOptions(reasoningPolicy).forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = {
                            onConfigChange(config.copy(reasoningEffort = option.effort))
                            reasoningDropdownExpanded = false
                        },
                    )
                }
            }
        }

        Text(
            text =
                if (reasoningPolicy.controlStyle == ApiReasoningControlStyleUi.XAI_MULTI_AGENT) {
                    "xAI multi-agent maps 4 agents to low reasoning and 16 agents to high reasoning."
                } else {
                    "Reasoning support varies by provider and model."
                },
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }

    if (parameterSupport.supportsMinP) {
        TuningSlider(
            label = "Min P",
            description =
                "Limits the next token choice to tokens with probability " +
                    "at least P times the probability of the most likely token.",
            value = config.minP.toFloat(),
            range = 0f..1f,
            onValueChange = { onConfigChange(config.copy(minP = it.toDouble())) },
            enabled = !config.minPDisabled && parameterSupport.supportsMinP,
        )
    }

    if (parameterSupport.supportsTemperature) {
        TuningSlider(
            label = "Temperature",
            description = "Controls randomness. Lower values are more deterministic; higher values are more creative.",
            value = config.temperature.toFloat(),
            range = 0f..2f,
            onValueChange = { onConfigChange(config.copy(temperature = it.toDouble())) },
            enabled = !config.temperatureDisabled && parameterSupport.supportsTemperature,
        )
    }

    if (parameterSupport.supportsTopP) {
        TuningSlider(
            label = "Top P",
            description = "Limits the next token choice to a subset of tokens whose cumulative probability exceeds P.",
            value = config.topP.toFloat(),
            range = 0f..1f,
            onValueChange = { onConfigChange(config.copy(topP = it.toDouble())) },
            enabled = !config.topPDisabled && parameterSupport.supportsTopP,
        )
    }

    if (parameterSupport.supportsFrequencyPenalty) {
        TuningSlider(
            label = "Frequency Penalty",
            description = "Penalizes tokens based on their frequency in the generated text so far.",
            value = config.frequencyPenalty.toFloat(),
            range = -2f..2f,
            onValueChange = { onConfigChange(config.copy(frequencyPenalty = it.toDouble())) },
            enabled = !config.frequencyPenaltyDisabled && parameterSupport.supportsFrequencyPenalty,
        )
    }

    if (parameterSupport.supportsPresencePenalty) {
        TuningSlider(
            label = "Presence Penalty",
            description = "Penalizes tokens based on whether they have appeared at least once in the generated text.",
            value = config.presencePenalty.toFloat(),
            range = -2f..2f,
            onValueChange = { onConfigChange(config.copy(presencePenalty = it.toDouble())) },
            enabled = !config.presencePenaltyDisabled,
        )
    }
}
