package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.byok.ModelSelectionBottomSheet
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption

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

internal data class ModelSelectionSheetIfVisibleArgs(
    val show: Boolean,
    val uiState: SettingsUiState,
    val draft: LiveVoiceProviderAssetUi,
    val onLiveVoiceAssetFieldChange: (LiveVoiceProviderAssetUi) -> Unit,
    val onUpdateModelSearchQuery: (String) -> Unit,
    val onToggleModelProviderFilter: (String) -> Unit,
    val onClearModelProviderFilters: () -> Unit,
    val onUpdateModelSortOption: (ModelSortOption) -> Unit,
    val onDismiss: () -> Unit,
)
