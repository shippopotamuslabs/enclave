package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@Preview(showBackground = true, name = "Live Voice Configure Screen")
@Composable
fun LiveVoiceConfigureScreenPreview() {
    EnclaveTheme {
        LiveVoiceConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    liveVoiceProviderEditor =
                        LiveVoiceProviderEditorUiState(
                            assetDraft =
                                LiveVoiceProviderAssetUi(
                                    displayName = "My OpenAI Live Voice",
                                    provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.OPENAI,
                                    voiceName = "alloy",
                                    modelName = ApiProviderUi.OPENAI.liveVoiceDefaultModelId,
                                ),
                        ),
                ),
            apiKey = "test-key",
            onNavigateBack = {},
            onLiveVoiceAssetFieldChange = {},
            onApiKeyChange = {},
            onSelectReusableApiCredential = {},
            onSaveLiveVoiceProvider = {},
            onFetchLiveVoiceModels = {},
            onUpdateModelSearchQuery = {},
            onToggleModelProviderFilter = {},
            onClearModelProviderFilters = {},
            onUpdateModelSortOption = {},
        )
    }
}
