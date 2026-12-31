package com.browntowndev.enclave.core.ui.component.assignment

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@Preview(showBackground = true, name = "Assignment Selection Content")
@Composable
private fun PreviewAssignmentSelectionContent() {
    EnclaveTheme {
        AssignmentSelectionContent(
            modifier = Modifier.padding(bottom = 32.dp),
            slotLabel = "Main",
            localAssets = emptyList(),
            apiAssets = emptyList(),
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            onDismiss = {},
            onSelect = {},
        )
    }
}

@Preview(showBackground = true, name = "Assignment Selection Provided (Light)")
@Preview(
    showBackground = true,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
    name = "Assignment Selection Provided (Dark)",
)
@Composable
private fun PreviewAssignmentSelectionProvided() {
    EnclaveTheme {
        AssignmentSelectionContent(
            modifier = Modifier.padding(bottom = 32.dp),
            slotLabel = "Main",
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
                    ),
                    ProvidedModelAssetUi(
                        modelId = "deepseek/deepseek-chat-v3.1",
                        displayName = "DeepSeek: DeepSeek V3.1",
                    ),
                    ProvidedModelAssetUi(
                        modelId = "meta-llama/llama-3.3-70b-instruct",
                        displayName = "Meta Llama: Llama 3.3 70B Instruct",
                        isMultimodal = true,
                        contextLength = 131072,
                        promptUsdPerMillion = 0.59,
                        completionUsdPerMillion = 0.79,
                        supportsReasoning = true,
                        allProvidersDown = true,
                    ),
                ),
            selectedProvidedModelId = "openai/gpt-5",
            onDismiss = {},
            onSelect = {},
        )
    }
}
