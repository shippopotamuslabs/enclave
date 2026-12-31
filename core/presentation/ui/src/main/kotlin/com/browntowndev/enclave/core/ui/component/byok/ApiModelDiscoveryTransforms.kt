package com.browntowndev.enclave.core.ui.component.byok

/**
 * Discovery-state transforms shared by every discovery quartet (API, media,
 * TTS): each returns a copy with [ApiModelDiscoveryUiState.filteredModels]
 * recomputed via [filterDiscoveredModels] under the given chat-capability
 * requirement, so search/filter/sort state can never drift from the list.
 */
fun ApiModelDiscoveryUiState.withSearchQuery(
    query: String,
    requireChatCapability: Boolean = true,
): ApiModelDiscoveryUiState = refiltered(copy(searchQuery = query), requireChatCapability)

fun ApiModelDiscoveryUiState.withProviderFilterToggled(
    providerName: String,
    requireChatCapability: Boolean = true,
): ApiModelDiscoveryUiState =
    refiltered(
        copy(
            providerFilters =
                if (providerName in providerFilters) {
                    providerFilters - providerName
                } else {
                    providerFilters + providerName
                },
        ),
        requireChatCapability,
    )

fun ApiModelDiscoveryUiState.withClearedProviderFilters(
    requireChatCapability: Boolean = true,
): ApiModelDiscoveryUiState = refiltered(copy(providerFilters = emptySet()), requireChatCapability)

fun ApiModelDiscoveryUiState.withSortOption(
    sortOption: ModelSortOption,
    requireChatCapability: Boolean = true,
): ApiModelDiscoveryUiState = refiltered(copy(sortOption = sortOption), requireChatCapability)

internal fun ApiModelDiscoveryUiState.refiltered(
    updated: ApiModelDiscoveryUiState,
    requireChatCapability: Boolean,
): ApiModelDiscoveryUiState =
    updated.copy(filteredModels = filterDiscoveredModels(updated.models, updated, requireChatCapability))

/** Replaces the entry matching [detail]'s id, or appends it when absent. */
fun mergeDiscoveredModel(
    models: List<DiscoveredApiModelUi>,
    detail: DiscoveredApiModelUi,
): List<DiscoveredApiModelUi> =
    if (models.any { it.modelId == detail.modelId }) {
        models.map { if (it.modelId == detail.modelId) detail else it }
    } else {
        models + detail
    }
