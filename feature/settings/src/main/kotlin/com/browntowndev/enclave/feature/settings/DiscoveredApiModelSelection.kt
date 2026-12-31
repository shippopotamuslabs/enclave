package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.normalizeFromDiscoveredModels
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

internal fun ApiProvidersTransientState.discoveredModelFor(preset: ApiModelConfigUi?): DiscoveredApiModel? =
    discoveredApiModels.find { it.id == preset?.modelId }

internal fun ApiProvidersTransientState.normalizeVisionCapability(
    preset: ApiModelConfigUi?,
    models: List<DiscoveredApiModel> = discoveredApiModels,
): ApiModelConfigUi? = normalizePresetFromDiscovery(preset, models)

internal fun ApiProvidersTransientState.normalizePresetFromDiscovery(
    preset: ApiModelConfigUi?,
    models: List<DiscoveredApiModel> = discoveredApiModels,
): ApiModelConfigUi? = preset?.normalizeFromDiscoveredModels(models.map { it.toUi() })

internal fun List<DiscoveredApiModel>.mergeSelectedModel(preset: ApiModelConfigUi?): List<DiscoveredApiModel> =
    when {
        preset == null || preset.modelId.isBlank() -> this
        any { it.id == preset.modelId } -> this
        else -> listOf(DiscoveredApiModel(id = preset.modelId)) + this
    }

internal fun List<DiscoveredApiModel>.filterLiveVoiceModels(provider: ApiProvider): List<DiscoveredApiModel> =
    filter { model ->
        when (provider) {
            ApiProvider.OPENAI -> model.id.contains("realtime", ignoreCase = true)
            ApiProvider.XAI -> model.id.contains("voice", ignoreCase = true) || model.isAudioGenerationCapable
            ApiProvider.GOOGLE -> model.id.contains("live", ignoreCase = true) || model.isAudioGenerationCapable
            else -> false
        }
    }

internal fun List<DiscoveredApiModel>.filterTtsModels(provider: ApiProvider): List<DiscoveredApiModel> =
    ApiProviderModelPolicy.filterTtsModels(this, provider)

internal fun List<DiscoveredApiModel>.filterChatModels(): List<DiscoveredApiModel> = filter { it.isChatCapable }
