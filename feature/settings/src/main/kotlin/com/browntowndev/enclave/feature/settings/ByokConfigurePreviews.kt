package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@Preview(showBackground = true, name = "BYOK Configure - Credentials")
@Composable
fun PreviewByokConfigureCredentials() {
    EnclaveTheme {
        ByokConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    apiProviderEditor =
                        ApiProviderEditorUiState(
                            assetDraft = MockSettingsData.apiModels[0],
                            presetDraft = null,
                        ),
                ),
            onNavigateToCustomHeaders = {},
            apiKey = "sk-....",
            searchApiKey = "",
            onNavigateBack = {},
            onApiModelAssetFieldChange = {},
            onApiModelConfigFieldChange = {},
            onApiKeyChange = {},
            onSearchEnabledChange = {},
            onSearchApiKeyChange = {},
            onClearSearchApiKey = {},
            onSelectReusableApiCredential = {},
            onFetchApiModels = {},
            onTestApiProviderConnection = {},
            onUpdateModelSearchQuery = {},
            onToggleModelProviderFilter = {},
            onClearModelProviderFilters = {},
            onUpdateModelSortOption = {},
            onSaveApiCredentials = {},
            onSaveApiModelConfig = {},
            onSaveSearchSettings = {},
        )
    }
}

@Preview(showBackground = true, name = "BYOK Configure - Preset with Headers")
@Composable
fun PreviewByokConfigurePresetWithHeaders() {
    EnclaveTheme {
        val headers =
            listOf(
                CustomHeaderUi("X-Custom-Header-1", "Value 1"),
                CustomHeaderUi("X-Custom-Header-2", "Value 2"),
                CustomHeaderUi("X-Custom-Header-3", "Value 3"),
                CustomHeaderUi("X-Custom-Header-4", "Value 4"),
            )
        val mockConfig =
            MockSettingsData.apiModels[0].configurations[0].copy(
                customHeaders = headers,
            )

        ByokConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    apiProviderEditor =
                        ApiProviderEditorUiState(
                            assetDraft = MockSettingsData.apiModels[0],
                            presetDraft = mockConfig,
                        ),
                ),
            apiKey = "",
            searchApiKey = "",
            onNavigateBack = {},
            onNavigateToCustomHeaders = {},
            onApiModelAssetFieldChange = {},
            onApiModelConfigFieldChange = {},
            onApiKeyChange = {},
            onSearchEnabledChange = {},
            onSearchApiKeyChange = {},
            onClearSearchApiKey = {},
            onSelectReusableApiCredential = {},
            onFetchApiModels = {},
            onTestApiProviderConnection = {},
            onUpdateModelSearchQuery = {},
            onToggleModelProviderFilter = {},
            onClearModelProviderFilters = {},
            onUpdateModelSortOption = {},
            onSaveApiCredentials = {},
            onSaveApiModelConfig = {},
            onSaveSearchSettings = {},
        )
    }
}

@Preview(showBackground = true, name = "BYOK Configure - Preset Tuning")
@Composable
fun PreviewByokConfigurePreset() {
    EnclaveTheme {
        ByokConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    apiProviderEditor =
                        ApiProviderEditorUiState(
                            assetDraft = MockSettingsData.apiModels[0],
                            presetDraft = MockSettingsData.apiModels[0].configurations[0],
                        ),
                ),
            apiKey = "",
            searchApiKey = "",
            onNavigateBack = {},
            onNavigateToCustomHeaders = {},
            onApiModelAssetFieldChange = {},
            onApiModelConfigFieldChange = {},
            onApiKeyChange = {},
            onSearchEnabledChange = {},
            onSearchApiKeyChange = {},
            onClearSearchApiKey = {},
            onSelectReusableApiCredential = {},
            onFetchApiModels = {},
            onTestApiProviderConnection = {},
            onUpdateModelSearchQuery = {},
            onToggleModelProviderFilter = {},
            onClearModelProviderFilters = {},
            onUpdateModelSortOption = {},
            onSaveApiCredentials = {},
            onSaveApiModelConfig = {},
            onSaveSearchSettings = {},
        )
    }
}

@Preview(showBackground = true, name = "BYOK Configure - OpenRouter Preset")
@Composable
fun PreviewByokConfigureOpenRouterPreset() {
    EnclaveTheme {
        ByokConfigureScreen(
            uiState =
                MockSettingsData.baseUiState.copy(
                    apiProviderEditor =
                        ApiProviderEditorUiState(
                            assetDraft = MockSettingsData.apiModels[2],
                            presetDraft = MockSettingsData.apiModels[2].configurations[0],
                        ),
                ),
            apiKey = "sk-or-....",
            searchApiKey = "",
            onNavigateBack = {},
            onNavigateToCustomHeaders = {},
            onApiModelAssetFieldChange = {},
            onApiModelConfigFieldChange = {},
            onApiKeyChange = {},
            onSearchEnabledChange = {},
            onSearchApiKeyChange = {},
            onClearSearchApiKey = {},
            onSelectReusableApiCredential = {},
            onFetchApiModels = {},
            onTestApiProviderConnection = {},
            onUpdateModelSearchQuery = {},
            onToggleModelProviderFilter = {},
            onClearModelProviderFilters = {},
            onUpdateModelSortOption = {},
            onSaveApiCredentials = {},
            onSaveApiModelConfig = {},
            onSaveSearchSettings = {},
        )
    }
}

