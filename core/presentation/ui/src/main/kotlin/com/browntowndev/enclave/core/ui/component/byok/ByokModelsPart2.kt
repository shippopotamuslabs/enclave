package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.core.ui.component.assignment.ApiReasoningEffortUi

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
    /** OpenRouter endpoint status (0 online, negative down); null when absent (ENC-1077). */
    val status: Int? = null,
)
