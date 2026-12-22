package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.ModelSelectionBottomSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelSelectionSheetIfVisible(modelSelectionSheetIfVisibleArgs: ModelSelectionSheetIfVisibleArgs) {
    if (!modelSelectionSheetIfVisibleArgs.show) return
    val discovery = modelSelectionSheetIfVisibleArgs.uiState.liveVoiceProviderEditor.discovery
    ModelSelectionBottomSheet(
        availableModels = discovery.models,
        filteredModels = discovery.filteredModels,
        searchQuery = discovery.searchQuery,
        providerFilters = discovery.providerFilters,
        sortOption = discovery.sortOption,
        onUpdateSearchQuery = modelSelectionSheetIfVisibleArgs.onUpdateModelSearchQuery,
        onToggleProviderFilter = modelSelectionSheetIfVisibleArgs.onToggleModelProviderFilter,
        onClearProviderFilters = modelSelectionSheetIfVisibleArgs.onClearModelProviderFilters,
        onUpdateSortOption = modelSelectionSheetIfVisibleArgs.onUpdateModelSortOption,
        onModelSelected = { selectedModelId ->
            modelSelectionSheetIfVisibleArgs.onLiveVoiceAssetFieldChange(
                modelSelectionSheetIfVisibleArgs.draft.copy(
                    modelName =
                    selectedModelId,
                ),
            )
        },
        onDismissRequest = modelSelectionSheetIfVisibleArgs.onDismiss,
    )
}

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
