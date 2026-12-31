package com.browntowndev.enclave.core.ui.component.assignment

import com.browntowndev.enclave.application.usecase.settings.ApiPresetDraft
import com.browntowndev.enclave.application.usecase.settings.ApiPresetRoutingPolicy
import com.browntowndev.enclave.application.usecase.settings.toApiModelConfiguration
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ApiModelSavedPricing

/**
 * Boundary mapping from the assignment UI model to the canonical application draft: the
 * single site that parses preset pricing strings and maps UI custom headers to pairs.
 * Presentation-only fields (`thinkingEnabled`, `isFreshPreset`) drop here. Settings saves
 * feed the returned draft to SaveApiPresetUseCase, which owns the draft-to-domain
 * conversion via the canonical application-layer converter.
 */
fun ApiModelConfigUi.toApiPresetDraft(): ApiPresetDraft =
    ApiPresetDraft(
        id = ApiModelConfigurationId(id),
        credentialsId = ApiCredentialsId(credentialsId),
        modelId = modelId,
        isMultimodal = isMultimodal,
        displayName = displayName,
        maxTokens = maxTokens,
        contextWindow = contextWindow,
        temperature = temperature,
        topP = topP,
        topK = topK,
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
        reasoningEffort = reasoningEffort?.toDomain(),
        includeReasoningContentOnRequest = includeReasoningContentOnRequest,
        customHeaders = customHeaders.map { it.key to it.value },
        openRouterRouting = openRouterRouting.toDomain(),
        pricing =
            ApiModelSavedPricing(
                promptUsdPerMillion = ApiModelPricingFormat.parseUsdPerMillion(promptPriceUsdPerMillion),
                completionUsdPerMillion = ApiModelPricingFormat.parseUsdPerMillion(completionPriceUsdPerMillion),
                cachedPromptUsdPerMillion = ApiModelPricingFormat.parseUsdPerMillion(cachedPromptPriceUsdPerMillion),
            ),
    )

/**
 * Inverse of [ApiModelAssetUiMapper.mapConfig] for assignment-UI round-trips. Delegates to
 * the canonical application draft conversion ([toApiPresetDraft] +
 * [com.browntowndev.enclave.application.usecase.settings.toApiModelConfiguration]) with
 * [ApiPresetRoutingPolicy.VERBATIM]: a UI model carries no provider, so routing is preserved
 * exactly instead of being provider-gated/pinned. Persisted saves must go through
 * SaveApiPresetUseCase or BulkAssignApiProviderUseCase, which supply the provider and use
 * gate-and-pin routing.
 */
fun ApiModelConfigUi.toDomain(): com.browntowndev.enclave.domain.model.config.ApiModelConfiguration =
    toApiPresetDraft().toApiModelConfiguration(
        apiCredentialsId = ApiCredentialsId(credentialsId),
        routingPolicy = ApiPresetRoutingPolicy.VERBATIM,
    )

/**
 * Normalizes a preset against its discovered model: multimodal flag, context
 * window, and the three pricing fields adopt discovered values when present.
 * Single implementation shared by onboarding and settings (settings converts
 * domain discoveries via [DiscoveredApiModel.toUi] and delegates here).
 */
fun ApiModelConfigUi.normalizeFromDiscoveredModels(models: List<DiscoveredApiModelUi>): ApiModelConfigUi {
    val discovered = models.find { it.modelId == modelId } ?: return this
    return copy(
        isMultimodal = discovered.isMultimodal ?: isMultimodal,
        contextWindow = discovered.contextWindowTokens?.toString() ?: contextWindow,
        promptPriceUsdPerMillion =
            discovered.promptPrice?.let(ApiModelPricingFormat::formatUsdPerMillion)
                ?: promptPriceUsdPerMillion,
        completionPriceUsdPerMillion =
            discovered.completionPrice?.let(ApiModelPricingFormat::formatUsdPerMillion)
                ?: completionPriceUsdPerMillion,
        cachedPromptPriceUsdPerMillion =
            discovered.cachedPromptPrice?.let(ApiModelPricingFormat::formatUsdPerMillion)
                ?: cachedPromptPriceUsdPerMillion,
    )
}
