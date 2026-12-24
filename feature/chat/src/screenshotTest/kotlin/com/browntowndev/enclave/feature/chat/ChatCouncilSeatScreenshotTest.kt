package com.browntowndev.enclave.feature.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentPickerChrome
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionContent
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionTab
import com.browntowndev.enclave.core.ui.component.assignment.ProvidedModelAssetUi
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/**
 * Goldens for the ENC-623 council seat picker and make-default prompt,
 * plus the ENC-633 chat swap make-default prompt (same overlay dispatch).
 * The dialog sample renders the production [CouncilSeatOverlays] dispatch
 * to [CouncilSeatDefaultDialog] from production state, never hand-copied
 * dialog copy (ENC-623 R1). The picker sample stages the production picker
 * content inside [EnclaveStagedSheet] driven by a production [ChatUiState]:
 * the live modal sheet records blank in the preview harness (ENC-443,
 * re-verified in ENC-623 R1: rendering CouncilSeatOverlays directly
 * produced a 100%-diff blank frame), so sheet goldens stage content on the
 * shared staged chrome exactly as ChatSheetsScreenshotTest does.
 */

@Composable
private fun CouncilSeatPickerSample() {
    val uiState =
        ChatUiState(
            councilSeatPicker =
                CouncilSeatPickerUi(seat = PipelineStepUi.DRAFT_ONE, slotLabel = "Draft One"),
            modelOverrideSheetProvidedAssets =
                listOf(
                    ProvidedModelAssetUi(
                        modelId = "openai/gpt-5",
                        displayName = "OpenAI: GPT-5",
                        isMultimodal = true,
                        contextLength = 400000,
                        promptUsdPerMillion = 1.25,
                        completionUsdPerMillion = 10.0,
                        supportsReasoning = true,
                    ),
                ),
        )
    val picker = uiState.councilSeatPicker ?: error("picker sample needs a picker")
    EnclaveStagedSheet {
        AssignmentSelectionContent(
            slotLabel = picker.slotLabel,
            localAssets = uiState.modelOverrideSheetLocalAssets,
            apiAssets = uiState.modelOverrideSheetApiAssets,
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            providedAssets = uiState.modelOverrideSheetProvidedAssets,
            selectedProvidedModelId = uiState.modelOverrideSheetSelectedProvidedModelId,
            initialTab = AssignmentSelectionTab.Provided,
            chrome = AssignmentPickerChrome.Chat,
            onDismiss = {},
            onSelect = {},
        )
    }
}

@Composable
private fun ChatSwapDefaultPromptSample() {
    ChatSwapOverlays(
        uiState =
            ChatUiState(
                pendingSwapDefaultPrompt =
                    ChatSwapDefaultPromptUi(
                        modelDisplayName = "OpenAI: GPT-5",
                        kind = ChatSwapDefaultKindUi.PROVIDED,
                        configId = "openai/gpt-5",
                    ),
            ),
        onConfirmSwapDefault = {},
        onDismissSwapDefault = {},
    )
}

@Composable
private fun CouncilSeatDefaultPromptSample() {
    CouncilSeatOverlays(
        uiState =
            ChatUiState(
                pendingSeatDefaultPrompt =
                    CouncilSeatDefaultPromptUi(
                        seat = PipelineStepUi.DRAFT_ONE,
                        seatLabel = "Draft One",
                        modelDisplayName = "OpenAI: GPT-5",
                    ),
            ),
        onDismissCouncilSeatPicker = {},
        onCouncilSeatSelected = {},
        onConfirmSeatDefault = {},
        onDismissSeatDefault = {},
    )
}

@PreviewTest
@Preview(name = "CouncilSeatPicker Tonal Light", showBackground = true)
@Composable
fun CouncilSeatPickerTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { CouncilSeatPickerSample() }
}

@PreviewTest
@Preview(name = "CouncilSeatPicker Tonal Dark", showBackground = true)
@Composable
fun CouncilSeatPickerTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { CouncilSeatPickerSample() }
}

@PreviewTest
@Preview(name = "CouncilSeatDefaultPrompt Tonal Light", showBackground = true)
@Composable
fun CouncilSeatDefaultPromptTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { CouncilSeatDefaultPromptSample() }
}

@PreviewTest
@Preview(name = "CouncilSeatDefaultPrompt Tonal Dark", showBackground = true)
@Composable
fun CouncilSeatDefaultPromptTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { CouncilSeatDefaultPromptSample() }
}

@PreviewTest
@Preview(name = "ChatSwapDefaultPrompt Tonal Light", showBackground = true)
@Composable
fun ChatSwapDefaultPromptTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ChatSwapDefaultPromptSample() }
}

@PreviewTest
@Preview(name = "ChatSwapDefaultPrompt Tonal Dark", showBackground = true)
@Composable
fun ChatSwapDefaultPromptTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ChatSwapDefaultPromptSample() }
}
