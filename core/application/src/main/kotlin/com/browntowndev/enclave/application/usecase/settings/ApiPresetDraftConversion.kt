package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.config.enforcePinningInvariant
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort

/**
 * Canonical draft-to-domain conversion for API presets: the single owner of the numeric
 * parsing fallbacks (4096/4096/40), blank custom-header filtering, the reasoning-effort
 * default, and OpenRouter routing gating/pinning. SaveApiPresetUseCase and
 * BulkAssignApiProviderUseCase both delegate here, so new [ApiModelConfiguration] fields
 * are wired once.
 *
 * [apiCredentialsId] is supplied by the caller that owns persistence ordering (the parent
 * credentials id for a settings save, the just-saved credentials id for bulk-assign); pass
 * [provider] whenever [routingPolicy] is [ApiPresetRoutingPolicy.GATE_AND_PIN].
 */
fun ApiPresetDraft.toApiModelConfiguration(
    apiCredentialsId: ApiCredentialsId,
    provider: ApiProvider? = null,
    defaultReasoningEffort: ApiReasoningEffort? = null,
    routingPolicy: ApiPresetRoutingPolicy = ApiPresetRoutingPolicy.GATE_AND_PIN,
): ApiModelConfiguration {
    val resolvedRouting =
        when (routingPolicy) {
            ApiPresetRoutingPolicy.GATE_AND_PIN -> {
                val resolvedProvider =
                    requireNotNull(provider) {
                        "Gate-and-pin routing requires a provider; pass VERBATIM for provider-less conversions"
                    }
                if (resolvedProvider == ApiProvider.OPENROUTER) {
                    openRouterRouting.enforcePinningInvariant()
                } else {
                    OpenRouterRoutingConfiguration()
                }
            }
            ApiPresetRoutingPolicy.VERBATIM -> openRouterRouting
        }
    return ApiModelConfiguration(
        id = id,
        apiCredentialsId = apiCredentialsId,
        modelId = modelId,
        isMultimodal = isMultimodal,
        displayName = displayName,
        maxTokens = maxTokens.toIntOrNull() ?: 4096,
        contextWindow = contextWindow.toIntOrNull() ?: 4096,
        temperature = temperature,
        topP = topP,
        topK = topK.toIntOrNull() ?: 40,
        minP = minP,
        frequencyPenalty = frequencyPenalty,
        presencePenalty = presencePenalty,
        maxTokensDisabled = maxTokensDisabled,
        temperatureDisabled = temperatureDisabled,
        topPDisabled = topPDisabled,
        topKDisabled = topKDisabled,
        minPDisabled = minPDisabled,
        frequencyPenaltyDisabled = frequencyPenaltyDisabled,
        presencePenaltyDisabled = presencePenaltyDisabled,
        systemPrompt = systemPrompt,
        reasoningEffort = reasoningEffort ?: defaultReasoningEffort,
        customHeaders =
            customHeaders
                .filter { (key, value) -> key.isNotBlank() && value.isNotBlank() }
                .associate { (key, value) -> key to value },
        openRouterRouting = resolvedRouting,
        pricing = pricing,
        includeReasoningContentOnRequest = includeReasoningContentOnRequest,
    )
}
