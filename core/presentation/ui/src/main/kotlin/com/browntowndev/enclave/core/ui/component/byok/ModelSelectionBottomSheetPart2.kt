package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelPricingFormat

internal fun androidx.compose.foundation.lazy.LazyListScope.modelProviderFilterItems(
    filteredProviders: List<String>,
    providerFilters: Set<String>,
    onToggleProviderFilter: (String) -> Unit,
) {
    items(filteredProviders, key = { it }, contentType = { "model_provider_filter" }) { provider ->
        val isSelected = providerFilters.contains(provider)
        EnclaveSelectionCard(
            title = provider,
            isSelected = isSelected,
            onClick = { onToggleProviderFilter(provider) },
        )
    }
}

internal fun androidx.compose.foundation.lazy.LazyListScope.modelListItems(
    filteredModels: List<DiscoveredApiModelUi>,
    onModelSelected: (String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    items(filteredModels, key = { it.modelId }, contentType = { "discovered_model" }) { model ->
        EnclaveSelectionCard(
            title = model.name ?: model.modelId,
            subtitle = modelSelectionSubtitle(model),
            onClick = {
                onModelSelected(model.modelId)
                onDismissRequest()
            },
        )
    }
}

private fun modelSelectionSubtitle(model: DiscoveredApiModelUi): String? {
    val parts = mutableListOf<String>()
    if (model.name != null) {
        parts += model.modelId
    }
    model.contextWindowTokens?.let { parts += "Ctx: ${it / 1000}k" }
    model.promptPrice?.let { parts += "In: ${ApiModelPricingFormat.displayUsdPerMillion(it)}" }
    model.completionPrice?.let { parts += "Out: ${ApiModelPricingFormat.displayUsdPerMillion(it)}" }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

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
