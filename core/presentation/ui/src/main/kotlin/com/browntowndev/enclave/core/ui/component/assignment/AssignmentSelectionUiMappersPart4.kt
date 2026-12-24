package com.browntowndev.enclave.core.ui.component.assignment

import com.browntowndev.enclave.core.ui.component.byok.ApiModelParameterSupportUi
import com.browntowndev.enclave.core.ui.component.byok.ApiReasoningControlStyleUi
import com.browntowndev.enclave.core.ui.component.byok.ApiReasoningPolicyUi
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterModelEndpointUi
import com.browntowndev.enclave.domain.model.config.OpenRouterModelEndpoint
import com.browntowndev.enclave.domain.model.inference.ApiModelParameterSupport
import com.browntowndev.enclave.domain.model.inference.ApiReasoningControlStyle
import com.browntowndev.enclave.domain.model.inference.ApiReasoningPolicy
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

/**
 * Inverse of [DiscoveredApiModel.toUi]; sits beside it so the pair cannot drift.
 * [DiscoveredApiModelUi.providerName] is presentation-derived (from the id prefix
 * in [DiscoveredApiModel.toUi]) and has no domain counterpart, so it drops here.
 */
fun DiscoveredApiModelUi.toDomain(): DiscoveredApiModel =
    DiscoveredApiModel(
        id = modelId,
        name = name,
        contextWindowTokens = contextWindowTokens,
        maxOutputTokens = maxOutputTokens,
        created = created,
        promptPrice = promptPrice,
        completionPrice = completionPrice,
        cachedPromptPrice = cachedPromptPrice,
        isMultimodal = isMultimodal,
        isChatCapable = isChatCapable,
        isImageGenerationCapable = isImageGenerationCapable,
        isVideoGenerationCapable = isVideoGenerationCapable,
        isAudioGenerationCapable = isAudioGenerationCapable,
        tasks = tasks.map { it.toDomain() }.toSet(),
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

fun ApiReasoningPolicy.toUi(): ApiReasoningPolicyUi =
    ApiReasoningPolicyUi(
        controlStyle =
            when (controlStyle) {
                ApiReasoningControlStyle.STANDARD -> ApiReasoningControlStyleUi.STANDARD
                ApiReasoningControlStyle.XAI_MULTI_AGENT -> ApiReasoningControlStyleUi.XAI_MULTI_AGENT
            },
        supportedEfforts = supportedEfforts.map { it.toAssignmentUi() },
        defaultEffort = defaultEffort.toAssignmentUi(),
    )

fun ApiModelParameterSupport.toUi(): ApiModelParameterSupportUi =
    ApiModelParameterSupportUi(
        reasoningPolicy = reasoningPolicy.toUi(),
        supportsMaxTokens = supportsMaxTokens,
        supportsTemperature = supportsTemperature,
        supportsTopP = supportsTopP,
        supportsTopK = supportsTopK,
        supportsMinP = supportsMinP,
        supportsFrequencyPenalty = supportsFrequencyPenalty,
        supportsPresencePenalty = supportsPresencePenalty,
        supportsReasoningEffort = supportsReasoningEffort,
    )

fun OpenRouterModelEndpoint.toUi(): OpenRouterModelEndpointUi =
    OpenRouterModelEndpointUi(
        providerName = providerName,
        providerSlug = providerSlug,
        contextLength = contextLength,
        promptPriceUsdPerMillion = promptPriceUsdPerMillion,
        completionPriceUsdPerMillion = completionPriceUsdPerMillion,
        quantization = quantization,
        isOperational = isOperational,
        uptime1d = uptime1d,
        latency30m = latency30m,
        throughput30m = throughput30m,
        status = status,
    )
