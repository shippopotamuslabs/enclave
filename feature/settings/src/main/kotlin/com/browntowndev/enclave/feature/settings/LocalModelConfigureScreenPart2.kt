package com.browntowndev.enclave.feature.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.PersistentTooltip
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionContent
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.byok.TuningSlider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveToggleRow
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@Composable
internal fun ContextWindowField(
    config: LocalModelConfigUi,
    onValueChange: (String) -> Unit,
    modifier: Modifier,
) {
    EnclaveOutlinedTextField(
        value = config.contextWindow,
        onValueChange = onValueChange,
        label = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Context Window")
                Spacer(modifier = Modifier.width(4.dp))
                PersistentTooltip(description = "Total tokens (input + output) the model can process at once.")
            }
        },
        modifier = modifier,
        keyboardOptions =
            KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = androidx.compose.ui.text.input.ImeAction.Next,
            ),
        readOnly = config.isSystemPreset,
        enabled = !config.isSystemPreset,
    )
}

@Composable
internal fun TuningSlidersSection(
    config: LocalModelConfigUi,
    isGgufFormat: Boolean,
    onConfigChange: (LocalModelConfigUi) -> Unit,
) {
    EnclaveOutlinedTextField(
        value = config.topK,
        onValueChange = { onConfigChange(config.copy(topK = it)) },
        label = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Top K")
                Spacer(modifier = Modifier.width(4.dp))
                PersistentTooltip(description = "Limits the next token choice to the K most likely tokens.")
            }
        },
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions =
            KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = androidx.compose.ui.text.input.ImeAction.Done,
            ),
        readOnly = config.isSystemPreset,
        enabled = !config.isSystemPreset,
    )

    TuningSlider(
        label = "Temperature",
        description = "Controls randomness. Lower values are more deterministic; higher values are more creative.",
        value = config.temperature.toFloat(),
        range = 0f..2f,
        onValueChange = { onConfigChange(config.copy(temperature = it.toDouble())) },
        enabled = !config.isSystemPreset,
    )

    TuningSlider(
        label = "Top P",
        description = "Limits the next token choice to a subset of tokens whose cumulative probability exceeds P.",
        value = config.topP.toFloat(),
        range = 0f..1f,
        onValueChange = { onConfigChange(config.copy(topP = it.toDouble())) },
        enabled = !config.isSystemPreset,
    )

    // Min P and Repetition Penalty are only supported by llama.cpp (GGUF).
    // LiteRT's SamplerConfig does not expose these sampling parameters.
    if (isGgufFormat) {
        TuningSlider(
            label = "Min P",
            description =
                "Limits the next token choice to tokens with probability " +
                    "at least P times the probability of the most likely token.",
            value = config.minP.toFloat(),
            range = 0f..1f,
            onValueChange = { onConfigChange(config.copy(minP = it.toDouble())) },
            enabled = !config.isSystemPreset,
        )

        TuningSlider(
            label = "Repetition Penalty",
            description = "Penalizes tokens that have already appeared, discouraging the model from repeating itself.",
            value = config.repetitionPenalty.toFloat(),
            range = 0f..2f,
            onValueChange = { onConfigChange(config.copy(repetitionPenalty = it.toDouble())) },
            enabled = !config.isSystemPreset,
        )
    }
}

@Composable
internal fun ThinkingSection(
    config: LocalModelConfigUi,
    reasoningBudgetVisible: Boolean,
    onConfigChange: (LocalModelConfigUi) -> Unit,
) {
    EnclaveToggleRow(
        title = "Thinking",
        checked = config.thinkingEnabled,
        onCheckedChange = { checked ->
            onConfigChange(updatedConfigForThinking(config, checked))
        },
        modifier = Modifier.testTag("ThinkingRow"),
        subtitle = "Enable extended reasoning.",
        enabled = !config.isSystemPreset,
        switchTestTag = "ThinkingSwitch",
    )

    AnimatedVisibility(
        visible = reasoningBudgetVisible,
        enter = slideInVertically(initialOffsetY = { -it }) + expandVertically(),
        exit = slideOutVertically(targetOffsetY = { -it }) + shrinkVertically(),
    ) {
        EnclaveOutlinedTextField(
            value = config.reasoningBudget,
            onValueChange = { onConfigChange(config.copy(reasoningBudget = it)) },
            label = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Reasoning Budget")
                    Spacer(modifier = Modifier.width(4.dp))
                    PersistentTooltip(
                        description =
                            "Maximum reasoning tokens before llama.cpp closes the thinking section. " +
                                "Defaults to 25% of the context window.",
                    )
                }
            },
            modifier = Modifier.fillMaxWidth().testTag("ReasoningBudgetField"),
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                ),
            readOnly = config.isSystemPreset,
            enabled = !config.isSystemPreset,
        )
    }
}

@Preview(showBackground = true, name = "Local Model Configure Screen - Editable")
@Composable
fun PreviewLocalModelConfigureScreenEditable() {
    EnclaveTheme {
        LocalModelConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    localModelEditor =
                        LocalModelEditorUiState(
                            configDraft = MockSettingsData.localModels[0].configurations[0].copy(isSystemPreset = false),
                        ),
                ),
            modelFormat = MODEL_FORMAT_GGUF,
            onNavigateBack = {},
            onConfigChange = {},
            onSave = {},
        )
    }
}

@Preview(showBackground = true, name = "Local Model Configure Screen - System Preset")
@Composable
fun PreviewLocalModelConfigureScreenSystem() {
    EnclaveTheme {
        LocalModelConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    localModelEditor =
                        LocalModelEditorUiState(
                            configDraft = MockSettingsData.localModels[0].configurations[0].copy(isSystemPreset = true),
                        ),
                ),
            modelFormat = MODEL_FORMAT_GGUF,
            onNavigateBack = {},
            onConfigChange = {},
            onSave = {},
        )
    }
}

@Preview(showBackground = true, name = "Assignment Selection Bottom Sheet (Local Model Screen)")
@Composable
fun PreviewLocalModelAssignmentSelectionBottomSheet() {
    EnclaveTheme {
        AssignmentSelectionContent(
            modifier = Modifier.padding(bottom = 32.dp),
            slotLabel = "Main",
            localAssets = MockSettingsData.localModels,
            apiAssets = MockSettingsData.apiModels,
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            onDismiss = {},
            onSelect = {},
        )
    }
}
