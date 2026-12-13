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
