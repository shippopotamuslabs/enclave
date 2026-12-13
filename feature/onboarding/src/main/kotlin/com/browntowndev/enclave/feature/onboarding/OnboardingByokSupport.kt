package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.ApiModelParameterSupportUi
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.domain.model.config.ApiModelPricingFormat
import com.browntowndev.enclave.domain.model.inference.DeepSeekEndpoint
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ZaiEndpoint

internal fun ApiConnectionTestStatus.resetIfSucceeded(): ApiConnectionTestStatus =
    if (this == ApiConnectionTestStatus.SUCCESS) ApiConnectionTestStatus.IDLE else this

internal fun apiModelParameterSupportUi(
    applyApiModelMetadataDefaultsUseCase: ApplyApiModelMetadataDefaultsUseCase,
    provider: ApiProviderUi,
    modelId: String,
): ApiModelParameterSupportUi =
    applyApiModelMetadataDefaultsUseCase
        .parameterSupport(provider = provider.toDomain(), modelId = modelId)
        .toUi()

/**
 * Base-URL outcome of a provider switch, mirroring the shared
 * ProviderSelectionField logic: Z.ai/DeepSeek force their official endpoints;
 * a blank or previous-provider-default URL adopts the new provider default;
 * a custom URL is kept.
 */
internal fun nextBaseUrlForProviderSwitch(
    previousProvider: ApiProviderUi,
    currentBaseUrl: String?,
    newProvider: ApiProviderUi,
): String? =
    when {
        newProvider == ApiProviderUi.DEEPSEEK -> DeepSeekEndpoint.OFFICIAL.baseUrl
        newProvider == ApiProviderUi.ZAI -> ZaiEndpoint.PUBLIC.baseUrl
        previousProvider == ApiProviderUi.ZAI -> newProvider.defaultBaseUrl
        currentBaseUrl.isNullOrBlank() ||
            currentBaseUrl == previousProvider.toDomain().defaultBaseUrl() ->
            newProvider.defaultBaseUrl
        else -> currentBaseUrl
    }

/** Mirrors Settings' normalizePresetFromDiscovery for the shared preset draft. */
internal fun normalizeOnboardingPreset(
    preset: ApiModelConfigUi,
    models: List<DiscoveredApiModelUi>,
): ApiModelConfigUi {
    val discovered = models.find { it.modelId == preset.modelId } ?: return preset
    return preset.copy(
        isMultimodal = discovered.isMultimodal ?: preset.isMultimodal,
        contextWindow = discovered.contextWindowTokens?.toString() ?: preset.contextWindow,
        promptPriceUsdPerMillion =
            discovered.promptPrice?.let(ApiModelPricingFormat::formatUsdPerMillion)
                ?: preset.promptPriceUsdPerMillion,
        completionPriceUsdPerMillion =
            discovered.completionPrice?.let(ApiModelPricingFormat::formatUsdPerMillion)
                ?: preset.completionPriceUsdPerMillion,
        cachedPromptPriceUsdPerMillion =
            discovered.cachedPromptPrice?.let(ApiModelPricingFormat::formatUsdPerMillion)
                ?: preset.cachedPromptPriceUsdPerMillion,
    )
}

internal fun DiscoveredApiModelUi.toDomainModel(): DiscoveredApiModel =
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

/** Chat-capability + search/provider-filter/sort, mirroring Settings' ApiDiscoveryUiFilter. */
@Suppress("CyclomaticComplexMethod")
internal fun filterOnboardingDiscoveredModels(
    models: List<DiscoveredApiModelUi>,
    discovery: ApiModelDiscoveryUiState,
    requireChatCapability: Boolean = true,
): List<DiscoveredApiModelUi> =
    models
        .filter { model ->
            if (requireChatCapability && !model.isChatCapable) {
                false
            } else if (discovery.searchQuery.isBlank()) {
                true
            } else {
                model.name?.contains(discovery.searchQuery, ignoreCase = true) == true ||
                    model.modelId.contains(discovery.searchQuery, ignoreCase = true)
            }
        }.filter { model ->
            discovery.providerFilters.isEmpty() || discovery.providerFilters.contains(model.providerName)
        }.sortedWith { a, b ->
            when (discovery.sortOption) {
                ModelSortOption.NEWEST -> {
                    val aCreated = a.created ?: 0L
                    val bCreated = b.created ?: 0L
                    if (aCreated != bCreated) {
                        bCreated.compareTo(aCreated)
                    } else {
                        (a.name ?: a.modelId).compareTo(b.name ?: b.modelId, ignoreCase = true)
                    }
                }

                ModelSortOption.PRICE_LOW_TO_HIGH -> {
                    val aHasPrice = a.promptPrice != null || a.completionPrice != null
                    val bHasPrice = b.promptPrice != null || b.completionPrice != null
                    when {
                        aHasPrice && bHasPrice -> {
                            val aPrice = (a.promptPrice ?: 0.0) + (a.completionPrice ?: 0.0)
                            val bPrice = (b.promptPrice ?: 0.0) + (b.completionPrice ?: 0.0)
                            if (aPrice != bPrice) {
                                aPrice.compareTo(bPrice)
                            } else {
                                (a.name ?: a.modelId).compareTo(b.name ?: b.modelId, ignoreCase = true)
                            }
                        }

                        aHasPrice -> -1
                        bHasPrice -> 1
                        else -> (a.name ?: a.modelId).compareTo(b.name ?: b.modelId, ignoreCase = true)
                    }
                }

                ModelSortOption.A_TO_Z -> {
                    (a.name ?: a.modelId).compareTo(b.name ?: b.modelId, ignoreCase = true)
                }
            }
        }

/** Mirrors Settings' filterMediaModels (capability + provider task candidacy). */
internal fun filterMediaModelsForOnboarding(
    models: List<DiscoveredApiModel>,
    capability: com.browntowndev.enclave.domain.model.config.MediaCapability,
    provider: com.browntowndev.enclave.domain.model.inference.ApiProvider,
): List<DiscoveredApiModel> =
    models.filter { model ->
        val matchesCapability =
            when (capability) {
                com.browntowndev.enclave.domain.model.config.MediaCapability.IMAGE -> model.isImageGenerationCapable
                com.browntowndev.enclave.domain.model.config.MediaCapability.VIDEO -> model.isVideoGenerationCapable
                com.browntowndev.enclave.domain.model.config.MediaCapability.MUSIC -> {
                    if (provider == com.browntowndev.enclave.domain.model.inference.ApiProvider.FAL) {
                        com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy.isFalMusicModelCandidate(model.id)
                    } else {
                        model.isAudioGenerationCapable
                    }
                }
            }
        matchesCapability
    }

internal fun String.isGoogleTtsModelCandidate(): Boolean = endsWith("-tts") || endsWith("-tts-preview")

/** Mirrors Settings' filterTtsModels. */
internal fun filterTtsModelsForOnboarding(
    models: List<DiscoveredApiModel>,
    provider: com.browntowndev.enclave.domain.model.inference.ApiProvider,
): List<DiscoveredApiModel> =
    models.filter { model ->
        when (provider) {
            com.browntowndev.enclave.domain.model.inference.ApiProvider.GOOGLE -> model.id.isGoogleTtsModelCandidate()
            com.browntowndev.enclave.domain.model.inference.ApiProvider.FAL ->
                com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy.isFalTtsModelCandidate(model.id)
            else -> model.id.isGoogleTtsModelCandidate() || model.isAudioGenerationCapable
        }
    }
