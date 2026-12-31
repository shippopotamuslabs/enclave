package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@Preview(showBackground = true, name = "Model Selection - Filtered")
@Composable
fun PreviewModelSelectionBottomSheet() {
    val mockModels =
        listOf(
            DiscoveredApiModelUi(
                modelId = "openai/gpt-4o",
                name = "GPT-4o",
                contextWindowTokens = 128000,
                promptPrice = 5.0,
                completionPrice = 15.0,
                providerName = "OpenAI",
                created = 1715558400L,
            ),
            DiscoveredApiModelUi(
                modelId = "anthropic/claude-3-5-sonnet",
                name = "Claude 3.5 Sonnet",
                contextWindowTokens = 200000,
                promptPrice = 3.0,
                completionPrice = 15.0,
                providerName = "Anthropic",
                created = 1718841600L,
            ),
        )

    EnclaveTheme(darkTheme = true) {
        ModelSelectionContent(
            availableModels = mockModels,
            filteredModels = mockModels,
            searchQuery = "",
            providerFilters = setOf("OpenAI"),
            sortOption = ModelSortOption.A_TO_Z,
            onUpdateSearchQuery = {},
            onToggleProviderFilter = {},
            onClearProviderFilters = {},
            onUpdateSortOption = {},
            onModelSelected = {},
            onDismissRequest = {},
        )
    }
}

@Preview(showBackground = true, name = "Model Selection - Searching")
@Composable
fun PreviewModelSelectionBottomSheetSearching() {
    EnclaveTheme(darkTheme = true) {
        ModelSelectionContent(
            availableModels = emptyList(),
            filteredModels = emptyList(),
            searchQuery = "grok",
            providerFilters = emptySet(),
            sortOption = ModelSortOption.A_TO_Z,
            onUpdateSearchQuery = {},
            onToggleProviderFilter = {},
            onClearProviderFilters = {},
            onUpdateSortOption = {},
            onModelSelected = {},
            onDismissRequest = {},
        )
    }
}

@Preview(showBackground = true, name = "Model Selection - Provider Filter")
@Composable
fun PreviewModelSelectionBottomSheetFiltered() {
    EnclaveTheme(darkTheme = true) {
        ModelSelectionContent(
            availableModels =
                listOf(
                    DiscoveredApiModelUi(modelId = "x-ai/grok", name = "Grok", providerName = "xAI"),
                    DiscoveredApiModelUi(modelId = "openai/gpt-4o", name = "GPT-4o", providerName = "OpenAI"),
                ),
            filteredModels = emptyList(),
            searchQuery = "",
            providerFilters = emptySet(),
            sortOption = ModelSortOption.A_TO_Z,
            onUpdateSearchQuery = {},
            onToggleProviderFilter = {},
            onClearProviderFilters = {},
            onUpdateSortOption = {},
            onModelSelected = {},
            onDismissRequest = {},
        )
    }
}
