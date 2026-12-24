package com.browntowndev.enclave.feature.chat

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentPickerChrome
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionContent
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionTab
import com.browntowndev.enclave.core.ui.component.assignment.ProvidedModelAssetUi
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/** Goldens for the ENC-623 council seat picker and make-default prompt. */

@Composable
private fun CouncilSeatPickerSample() {
    EnclaveStagedSheet {
        AssignmentSelectionContent(
            slotLabel = "Draft One",
            localAssets = emptyList(),
            apiAssets = emptyList(),
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            providedAssets =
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
            selectedProvidedModelId = null,
            initialTab = AssignmentSelectionTab.Provided,
            chrome = AssignmentPickerChrome.Chat,
            onDismiss = {},
            onSelect = {},
        )
    }
}

@Composable
private fun CouncilSeatDefaultPromptSample() {
    EnclaveAlertDialog(
        onDismissRequest = {},
        title = { Text(text = "Use this model as the default?") },
        text = {
            Text(
                text =
                    "Use OpenAI: GPT-5 as the default model for the Draft One seat? " +
                        "This changes the default for future council chats.",
            )
        },
        confirmButton = {
            EnclaveTextButton(text = "Make default", onClick = {})
        },
        dismissButton = {
            EnclaveTextButton(text = "This chat only", onClick = {})
        },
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
