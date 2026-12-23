package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.core.ui.component.assignment.ApiReasoningEffortUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaTaskUi

@Immutable
data class DiscoveredApiModelUi(
    val modelId: String,
    val name: String? = null,
    val contextWindowTokens: Int? = null,
    val maxOutputTokens: Int? = null,
    val created: Long? = null,
    val promptPrice: Double? = null,
    val completionPrice: Double? = null,
    val cachedPromptPrice: Double? = null,
    val providerName: String? = null,
    val isMultimodal: Boolean? = null,
    val isChatCapable: Boolean = true,
    val isImageGenerationCapable: Boolean = false,
    val isVideoGenerationCapable: Boolean = false,
    val isAudioGenerationCapable: Boolean = false,
    val tasks: Set<MediaTaskUi> = emptySet(),
)

@Immutable
data class ApiModelDiscoveryUiState(
    val models: List<DiscoveredApiModelUi> = emptyList(),
    val filteredModels: List<DiscoveredApiModelUi> = emptyList(),
    val isLoading: Boolean = false,
    val isTruncated: Boolean = false,
    val searchQuery: String = "",
    val providerFilters: Set<String> = emptySet(),
    val sortOption: ModelSortOption = ModelSortOption.A_TO_Z,
)

/**
 * Chat-capability (when [requireChatCapability]) + search/provider-filter/sort over
 * discovered models: the single implementation shared by onboarding and settings
 * discovery UI, so sort/search semantics cannot drift between features.
 */
@Suppress("CyclomaticComplexMethod")
fun filterDiscoveredModels(
    models: List<DiscoveredApiModelUi>,
    discovery: ApiModelDiscoveryUiState,
    requireChatCapability: Boolean = true,
): List<DiscoveredApiModelUi> =
    models
        .filter { model -> modelMatchesDiscovery(model, discovery, requireChatCapability) }
        .filter { model ->
            discovery.providerFilters.isEmpty() || discovery.providerFilters.contains(model.providerName)
        }.sortedWith { a, b -> compareDiscoveredModels(a, b, discovery.sortOption) }

private fun modelMatchesDiscovery(
    model: DiscoveredApiModelUi,
    discovery: ApiModelDiscoveryUiState,
    requireChatCapability: Boolean,
): Boolean =
    when {
        requireChatCapability && !model.isChatCapable -> false
        discovery.searchQuery.isBlank() -> true
        else ->
            model.name?.contains(discovery.searchQuery, ignoreCase = true) == true ||
                model.modelId.contains(discovery.searchQuery, ignoreCase = true)
    }

private fun compareDiscoveredModels(
    a: DiscoveredApiModelUi,
    b: DiscoveredApiModelUi,
    sortOption: ModelSortOption,
): Int =
    when (sortOption) {
        ModelSortOption.NEWEST -> compareByNewest(a, b)
        ModelSortOption.PRICE_LOW_TO_HIGH -> compareByPrice(a, b)
        ModelSortOption.A_TO_Z -> compareByName(a, b)
    }

private fun compareByName(
    a: DiscoveredApiModelUi,
    b: DiscoveredApiModelUi,
): Int = (a.name ?: a.modelId).compareTo(b.name ?: b.modelId, ignoreCase = true)

private fun compareByNewest(
    a: DiscoveredApiModelUi,
    b: DiscoveredApiModelUi,
): Int {
    val aCreated = a.created ?: 0L
    val bCreated = b.created ?: 0L
    return if (aCreated != bCreated) {
        bCreated.compareTo(aCreated)
    } else {
        compareByName(a, b)
    }
}

private fun compareByPrice(
    a: DiscoveredApiModelUi,
    b: DiscoveredApiModelUi,
): Int {
    val aHasPrice = a.promptPrice != null || a.completionPrice != null
    val bHasPrice = b.promptPrice != null || b.completionPrice != null
    return when {
        aHasPrice && bHasPrice -> comparePricedModels(a, b)
        aHasPrice -> -1
        bHasPrice -> 1
        else -> compareByName(a, b)
    }
}

private fun comparePricedModels(
    a: DiscoveredApiModelUi,
    b: DiscoveredApiModelUi,
): Int {
    val aPrice = (a.promptPrice ?: 0.0) + (a.completionPrice ?: 0.0)
    val bPrice = (b.promptPrice ?: 0.0) + (b.completionPrice ?: 0.0)
    return if (aPrice != bPrice) {
        aPrice.compareTo(bPrice)
    } else {
        compareByName(a, b)
    }
}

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

private fun ApiModelDiscoveryUiState.refiltered(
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

@Immutable
data class ModelDiscoveryFieldCallbacks(
    val onFetchModels: () -> Unit,
    val onUpdateSearchQuery: (String) -> Unit,
    val onToggleProviderFilter: (String) -> Unit,
    val onClearProviderFilters: () -> Unit,
    val onUpdateSortOption: (ModelSortOption) -> Unit,
)

@Immutable
data class OpenRouterEndpointsUiState(
    val endpoints: List<OpenRouterModelEndpointUi> = emptyList(),
    val isLoading: Boolean = false,
    val hasError: Boolean = false,
)

enum class ModelSortOption {
    A_TO_Z,
    NEWEST,
    PRICE_LOW_TO_HIGH,
}

enum class ApiConnectionTestStatus {
    IDLE,
    TESTING,
    SUCCESS,
}

@Immutable
enum class ApiReasoningControlStyleUi {
    STANDARD,
    XAI_MULTI_AGENT,
}

@Immutable
data class ApiReasoningPolicyUi(
    val controlStyle: ApiReasoningControlStyleUi,
    val supportedEfforts: List<ApiReasoningEffortUi>,
    val defaultEffort: ApiReasoningEffortUi,
)

@Immutable
data class ApiModelParameterSupportUi(
    val reasoningPolicy: ApiReasoningPolicyUi,
    val supportsMaxTokens: Boolean = true,
    val supportsTemperature: Boolean = true,
    val supportsTopP: Boolean = true,
    val supportsTopK: Boolean = true,
    val supportsMinP: Boolean = true,
    val supportsFrequencyPenalty: Boolean = true,
    val supportsPresencePenalty: Boolean = true,
    val supportsReasoningEffort: Boolean = true,
) {
    companion object {
        val DEFAULT =
            ApiModelParameterSupportUi(
                reasoningPolicy =
                    ApiReasoningPolicyUi(
                        controlStyle = ApiReasoningControlStyleUi.STANDARD,
                        supportedEfforts =
                            listOf(
                                ApiReasoningEffortUi.LOW,
                                ApiReasoningEffortUi.MEDIUM,
                                ApiReasoningEffortUi.HIGH,
                                ApiReasoningEffortUi.XHIGH,
                            ),
                        defaultEffort = ApiReasoningEffortUi.LOW,
                    ),
            )
    }
}

@Immutable
data class OpenRouterModelEndpointUi(
    val providerName: String,
    val providerSlug: String,
    val contextLength: Int,
    val promptPriceUsdPerMillion: Double,
    val completionPriceUsdPerMillion: Double,
    val quantization: String,
    val isOperational: Boolean,
    val uptime1d: Double?,
    val latency30m: Double?,
    val throughput30m: Double?,
)
