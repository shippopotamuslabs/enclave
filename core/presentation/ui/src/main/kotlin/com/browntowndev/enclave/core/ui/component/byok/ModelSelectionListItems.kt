package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.lazy.items
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelPricingFormat
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard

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
