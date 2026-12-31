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

fun DiscoveredApiModel.toUi(): DiscoveredApiModelUi {
    val provider = if (id.contains("/")) id.substringBefore("/") else null
    return DiscoveredApiModelUi(
        modelId = id,
        name = name,
        contextWindowTokens = contextWindowTokens,
        maxOutputTokens = maxOutputTokens,
        created = created,
        promptPrice = promptPrice,
        completionPrice = completionPrice,
        cachedPromptPrice = cachedPromptPrice,
        providerName = provider,
        isMultimodal = isMultimodal,
        isChatCapable = isChatCapable,
        isImageGenerationCapable = isImageGenerationCapable,
        isVideoGenerationCapable = isVideoGenerationCapable,
        isAudioGenerationCapable = isAudioGenerationCapable,
        tasks = tasks.map { it.toAssignmentUi() }.toSet(),
        hasResolvedFalDetail = hasResolvedFalDetail,
    )
}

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
