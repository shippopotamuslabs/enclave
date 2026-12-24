package com.browntowndev.enclave.core.ui.component.assignment

import com.browntowndev.enclave.application.usecase.settings.ApiPresetDraft
import com.browntowndev.enclave.application.usecase.settings.ApiPresetRoutingPolicy
import com.browntowndev.enclave.application.usecase.settings.toApiModelConfiguration
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ApiModelSavedPricing
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

fun ApiReasoningEffortUi.toDomain(): com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort =
    when (this) {
        ApiReasoningEffortUi.NONE -> com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort.NONE
        ApiReasoningEffortUi.LOW -> com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort.LOW
        ApiReasoningEffortUi.MEDIUM -> com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort.MEDIUM
        ApiReasoningEffortUi.HIGH -> com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort.HIGH
        ApiReasoningEffortUi.XHIGH -> com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort.XHIGH
    }

fun AssignmentModelTypeUi.toDomain(): com.browntowndev.enclave.domain.model.inference.ModelType =
    when (this) {
        AssignmentModelTypeUi.VISION -> com.browntowndev.enclave.domain.model.inference.ModelType.VISION
        AssignmentModelTypeUi.DRAFT_ONE -> com.browntowndev.enclave.domain.model.inference.ModelType.DRAFT_ONE
        AssignmentModelTypeUi.DRAFT_TWO -> com.browntowndev.enclave.domain.model.inference.ModelType.DRAFT_TWO
        AssignmentModelTypeUi.MAIN -> com.browntowndev.enclave.domain.model.inference.ModelType.MAIN
        AssignmentModelTypeUi.DEFAULT -> com.browntowndev.enclave.domain.model.inference.ModelType.DEFAULT
        AssignmentModelTypeUi.FAST -> com.browntowndev.enclave.domain.model.inference.ModelType.FAST
        AssignmentModelTypeUi.THINKING -> com.browntowndev.enclave.domain.model.inference.ModelType.THINKING
        AssignmentModelTypeUi.FINAL_SYNTHESIS -> com.browntowndev.enclave.domain.model.inference.ModelType.FINAL_SYNTHESIS
        else -> toDomainMedia()
    }

private fun AssignmentModelTypeUi.toDomainMedia(): com.browntowndev.enclave.domain.model.inference.ModelType =
    when (this) {
        AssignmentModelTypeUi.TTS -> com.browntowndev.enclave.domain.model.inference.ModelType.TTS
        AssignmentModelTypeUi.LIVE_VOICE -> com.browntowndev.enclave.domain.model.inference.ModelType.LIVE_VOICE
        AssignmentModelTypeUi.IMAGE_GENERATION -> com.browntowndev.enclave.domain.model.inference.ModelType.IMAGE_GENERATION
        AssignmentModelTypeUi.IMAGE_EDIT -> com.browntowndev.enclave.domain.model.inference.ModelType.IMAGE_EDIT
        AssignmentModelTypeUi.VIDEO_GENERATION -> com.browntowndev.enclave.domain.model.inference.ModelType.VIDEO_GENERATION
        AssignmentModelTypeUi.IMAGE_TO_VIDEO -> com.browntowndev.enclave.domain.model.inference.ModelType.IMAGE_TO_VIDEO
        AssignmentModelTypeUi.MUSIC_GENERATION -> com.browntowndev.enclave.domain.model.inference.ModelType.MUSIC_GENERATION
        else -> com.browntowndev.enclave.domain.model.inference.ModelType.UNASSIGNED
    }

fun OpenRouterRoutingConfigurationUi.toDomain(): com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration =
    com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration(
        providerSort =
            when (providerSort) {
                OpenRouterProviderSortUi.PRICE -> com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort.PRICE
                OpenRouterProviderSortUi.LATENCY -> com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort.LATENCY
                OpenRouterProviderSortUi.THROUGHPUT -> com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort.THROUGHPUT
            },
        allowFallbacks = allowFallbacks,
        requireParameters = requireParameters,
        dataCollectionPolicy =
            when (dataCollectionPolicy) {
                OpenRouterDataCollectionPolicyUi.ALLOW -> com.browntowndev.enclave.domain.model.config.OpenRouterDataCollectionPolicy.ALLOW
                OpenRouterDataCollectionPolicyUi.DENY -> com.browntowndev.enclave.domain.model.config.OpenRouterDataCollectionPolicy.DENY
            },
        zeroDataRetention = zeroDataRetention,
        preferredProvider = preferredProvider,
    )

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
    )
}
