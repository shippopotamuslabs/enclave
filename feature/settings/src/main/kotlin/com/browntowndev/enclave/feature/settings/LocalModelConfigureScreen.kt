package com.browntowndev.enclave.feature.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.PersistentTooltip
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionContent
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.byok.ConfigurationHeader
import com.browntowndev.enclave.core.ui.component.byok.SystemPromptEditSheet
import com.browntowndev.enclave.core.ui.component.byok.TuningSlider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveToggleRow
import com.browntowndev.enclave.core.ui.component.enclave.enclaveOutlinedTextFieldColors
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveProviderConfigureScaffold
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat

/** Model format string constant for GGUF models handled by llama.cpp. */
internal val MODEL_FORMAT_GGUF = ModelFileFormat.GGUF.apiValue

/** Model format string constant for LiteRT models handled by the LiteRT engine. */
internal const val MODEL_FORMAT_LITERT = "LiteRT"

@Composable
internal fun LocalModelConfigureRoute(
    onNavigateBack: () -> Unit,
    viewModel: SettingsViewModel,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val handleBack: () -> Unit = {
        viewModel.onClearSelectedLocalModel()
        onNavigateBack()
    }

    LocalModelConfigureScreen(
        uiState = uiState,
        modelFormat = uiState.localModelEditor.selectedAsset?.format ?: MODEL_FORMAT_GGUF,
        onNavigateBack = handleBack,
        onConfigChange = viewModel::onLocalModelConfigFieldChange,
        onSave = {
            viewModel.onSaveLocalModelConfig(onSuccess = {
                viewModel.onClearSelectedLocalModel()
                onNavigateBack()
            })
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalModelConfigureScreen(
    uiState: SettingsUiState,
    modelFormat: String,
    onNavigateBack: () -> Unit,
    onConfigChange: (LocalModelConfigUi) -> Unit,
    onSave: () -> Unit,
) {
    val config = uiState.localModelEditor.configDraft ?: LocalModelConfigUi()
    // LiteRT SamplerConfig only supports temperature, topP, topK — not maxTokens, minP, or repetitionPenalty.
    val isGgufFormat = modelFormat == MODEL_FORMAT_GGUF
    var showSystemPromptSheet by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scrollState = rememberScrollState()

    val reasoningBudgetVisible = isGgufFormat && config.thinkingEnabled
    // Follow the reasoning budget field as it expands/shrinks at the bottom of the form.
    // Re-animating until maxValue settles keeps the scroll in sync with the size animation.
    var lastBudgetVisible by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(reasoningBudgetVisible) {
        val previous = lastBudgetVisible
        lastBudgetVisible = reasoningBudgetVisible
        if (previous == null || previous == reasoningBudgetVisible) return@LaunchedEffect
        var target = -1
        while (scrollState.maxValue != target) {
            target = scrollState.maxValue
            scrollState.animateScrollTo(target)
        }
    }

    val isSaveEnabled = isSaveEnabledFor(config, isGgufFormat)

    EnclaveProviderConfigureScaffold(
        title = "Configure Local Preset",
        saveText = "Save Preset",
        saveEnabled = isSaveEnabled,
        onNavigateBack = onNavigateBack,
        onSave = onSave,
        scrollState = scrollState,
        saveVisible = !config.isSystemPreset,
        saveButtonTestTag = "SaveButton",
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        PresetNameField(config, onConfigChange)

        SystemPromptSection(
            config = config,
            onConfigChange = onConfigChange,
            showSheet = showSystemPromptSheet,
            sheetState = sheetState,
            onShowSheetChange = { showSystemPromptSheet = it },
        )

        ConfigurationHeader("Context")

        ContextSection(config, isGgufFormat, onConfigChange)

        ConfigurationHeader("Tuning")

        TuningSlidersSection(config, isGgufFormat, onConfigChange)

        ThinkingSection(config, reasoningBudgetVisible, onConfigChange)

    }
}

private fun isSaveEnabledFor(
    config: LocalModelConfigUi,
    isGgufFormat: Boolean,
): Boolean {
    val budgetValid =
        !isGgufFormat || !config.thinkingEnabled || config.reasoningBudget.toIntOrNull() != null
    return !config.isSystemPreset &&
        config.displayName.isNotBlank() &&
        config.contextWindow.isNotBlank() &&
        budgetValid
}

private fun updatedConfigForContextWindow(
    config: LocalModelConfigUi,
    newContextWindow: String,
): LocalModelConfigUi {
    val oldContextWindow = config.contextWindow.toIntOrNull() ?: 4096
    val oldDefault = LocalModelConfigUi.defaultReasoningBudget(oldContextWindow)
    val newDefault =
        LocalModelConfigUi.defaultReasoningBudget(
            newContextWindow.toIntOrNull() ?: 4096,
        )
    return config.copy(
        contextWindow = newContextWindow,
        reasoningBudget =
            if (config.reasoningBudget.toIntOrNull() == oldDefault) {
                newDefault.toString()
            } else {
                config.reasoningBudget
            },
    )
}

private fun updatedConfigForThinking(
    config: LocalModelConfigUi,
    checked: Boolean,
): LocalModelConfigUi {
    val updatedBudget =
        if (needsDefaultReasoningBudget(config, checked)) {
            val cw = config.contextWindow.toIntOrNull() ?: 4096
            LocalModelConfigUi.defaultReasoningBudget(cw).toString()
        } else {
            config.reasoningBudget
        }
    return config.copy(
        thinkingEnabled = checked,
        reasoningBudget = updatedBudget,
    )
}

private fun needsDefaultReasoningBudget(
    config: LocalModelConfigUi,
    checked: Boolean,
): Boolean =
    checked && (config.reasoningBudget.isBlank() || config.reasoningBudget == "0")

@Composable
private fun PresetNameField(
    config: LocalModelConfigUi,
    onConfigChange: (LocalModelConfigUi) -> Unit,
) {
    EnclaveOutlinedTextField(
        value = config.displayName,
        onValueChange = { onConfigChange(config.copy(displayName = it)) },
        label = { Text("Preset Name (e.g. Creative)") },
        modifier = Modifier.fillMaxWidth().testTag("DisplayNameField"),
        keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Next),
        readOnly = config.isSystemPreset,
        enabled = !config.isSystemPreset,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SystemPromptSection(
    config: LocalModelConfigUi,
    onConfigChange: (LocalModelConfigUi) -> Unit,
    showSheet: Boolean,
    sheetState: androidx.compose.material3.SheetState,
    onShowSheetChange: (Boolean) -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(
                    if (!config.isSystemPreset) {
                        Modifier.clickable { onShowSheetChange(true) }
                    } else {
                        Modifier
                    },
                ),
    ) {
        EnclaveOutlinedTextField(
            value = config.systemPrompt.ifBlank { "Tap to edit system prompt" },
            onValueChange = {},
            label = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("System Prompt")
                    Spacer(modifier = Modifier.width(4.dp))
                    PersistentTooltip(
                        description =
                            "Certain pipeline slots (like Crew Mode or Vision) require " +
                                "specialized system prompts to function correctly. " +
                                "Use the Import button to load a template.",
                    )
                }
            },
            enabled = false,
            readOnly = true,
            modifier = Modifier.fillMaxWidth(),
            minLines = 4,
            maxLines = 4,
            colors = enclaveOutlinedTextFieldColors(),
        )
    }

    SystemPromptEditSheet(
        visible = showSheet,
        prompt = config.systemPrompt,
        onPromptChange = { onConfigChange(config.copy(systemPrompt = it)) },
        onDismiss = { onShowSheetChange(false) },
        sheetState = sheetState,
    )
}

@Composable
private fun ContextSection(
    config: LocalModelConfigUi,
    isGgufFormat: Boolean,
    onConfigChange: (LocalModelConfigUi) -> Unit,
) {
    // Max Tokens is only supported by llama.cpp (GGUF). LiteRT's SamplerConfig
    // has no output token limit — the engine generates until natural stop.
    if (isGgufFormat) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            EnclaveOutlinedTextField(
                value = config.maxTokens,
                onValueChange = { onConfigChange(config.copy(maxTokens = it)) },
                label = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Max Tokens")
                        Spacer(modifier = Modifier.width(4.dp))
                        PersistentTooltip(description = "Maximum number of tokens the model can generate in a single response.")
                    }
                },
                modifier = Modifier.weight(1f),
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = androidx.compose.ui.text.input.ImeAction.Next,
                    ),
                readOnly = config.isSystemPreset,
                enabled = !config.isSystemPreset,
            )

            EnclaveOutlinedTextField(
                value = config.contextWindow,
                onValueChange = { newContextWindow ->
                    onConfigChange(updatedConfigForContextWindow(config, newContextWindow))
                },
                label = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Context Window")
                        Spacer(modifier = Modifier.width(4.dp))
                        PersistentTooltip(description = "Total tokens (input + output) the model can process at once.")
                    }
                },
                modifier = Modifier.weight(1f).testTag("ContextWindowField"),
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = androidx.compose.ui.text.input.ImeAction.Next,
                    ),
                readOnly = config.isSystemPreset,
                enabled = !config.isSystemPreset,
            )
        }
    } else {
        EnclaveOutlinedTextField(
            value = config.contextWindow,
            onValueChange = { onConfigChange(config.copy(contextWindow = it)) },
            label = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Context Window")
                    Spacer(modifier = Modifier.width(4.dp))
                    PersistentTooltip(description = "Total tokens (input + output) the model can process at once.")
                }
            },
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Next,
                ),
            readOnly = config.isSystemPreset,
            enabled = !config.isSystemPreset,
        )
    }
}

@Composable
private fun TuningSlidersSection(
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
private fun ThinkingSection(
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
