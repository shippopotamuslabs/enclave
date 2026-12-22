package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import com.browntowndev.enclave.application.port.media.LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED
import kotlinx.coroutines.flow.first

// ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal fun pickCandidate(
    modelType: ModelType,
    localAssets: List<LocalModelAsset>,
    apiAssets: List<ApiModelAsset>,
    ttsProviders: List<TtsProviderAsset>,
    mediaProviders: List<MediaProviderAsset>,
    capabilities: com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities,
 ): DefaultModelTarget? =
    when (modelType) {
        ModelType.VISION -> pickVisionCandidate(apiAssets)
        ModelType.TTS -> pickTtsCandidate(ttsProviders)
        ModelType.IMAGE_GENERATION ->
            pickImageSlotCandidate(
                localConfigId = firstLocalImageGenerationConfig(localAssets, capabilities),
                mediaProviders = mediaProviders,
            )
        ModelType.IMAGE_EDIT ->
            pickImageSlotCandidate(
                localConfigId = firstLocalImageEditConfig(localAssets, capabilities),
                mediaProviders = mediaProviders,
            )
        ModelType.VIDEO_GENERATION, ModelType.IMAGE_TO_VIDEO ->
            pickMediaCandidate(
                mediaProviders = mediaProviders,
                capability = MediaCapability.VIDEO,
            )
        ModelType.MUSIC_GENERATION ->
            pickMediaCandidate(
                mediaProviders = mediaProviders,
                capability = MediaCapability.MUSIC,
            )
        ModelType.UNASSIGNED -> null
        else -> firstTextCandidate(localAssets, apiAssets)
    }

/** VISION picks the first multimodal API configuration. */
internal fun pickVisionCandidate(apiAssets: List<ApiModelAsset>): DefaultModelTarget? =
    firstMultimodalApi(apiAssets)?.let { DefaultModelTarget.Api(it) }

/** TTS picks the first TTS provider. */
internal fun pickTtsCandidate(ttsProviders: List<TtsProviderAsset>): DefaultModelTarget? =
    ttsProviders.firstOrNull()?.id?.let { DefaultModelTarget.Tts(it) }

/** Image slots prefer the local config, falling back to the first IMAGE media provider. */
internal fun pickImageSlotCandidate(
    localConfigId: LocalModelConfigurationId?,
    mediaProviders: List<MediaProviderAsset>,
): DefaultModelTarget? =
    localConfigId?.let { DefaultModelTarget.Local(it) }
        ?: pickMediaCandidate(
            mediaProviders = mediaProviders,
            capability = MediaCapability.IMAGE,
        )

/** Media slots pick the first provider offering [capability]. */
internal fun pickMediaCandidate(
    mediaProviders: List<MediaProviderAsset>,
    capability: MediaCapability,
): DefaultModelTarget? =
    mediaProviders
        .firstOrNull { it.capability == capability }
        ?.id
        ?.let { DefaultModelTarget.Media(it) }

internal fun firstTextCandidate(
    localAssets: List<LocalModelAsset>,
    apiAssets: List<ApiModelAsset>,
): DefaultModelTarget? {
    val localId =
        localAssets
            .firstOrNull()
            ?.configurations
            ?.firstOrNull()
            ?.id
    if (localId != null) return DefaultModelTarget.Local(localId)
    val apiId =
        apiAssets
            .asSequence()
            .flatMap { it.configurations.asSequence() }
            .firstOrNull()
            ?.id
    return apiId?.let { DefaultModelTarget.Api(it) }
}

internal fun firstLocalImageGenerationConfig(
    localAssets: List<LocalModelAsset>,
    capabilities: com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities,
): LocalModelConfigurationId? {
    if (!LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED) {
        return null
    }
    // Prefer the highest-priority installable model (SDXL over SD1.5) for the slot.
    return localAssets
        .asSequence()
        .flatMap { asset -> asset.configurations.asSequence().map { asset to it } }
        .filter { (_, config) ->
            ModelType.IMAGE_GENERATION in config.defaultAssignments &&
                isLocalImageConfigEligible(
                    ModelType.IMAGE_GENERATION,
                    config.id,
                    localAssets,
                    capabilities,
                )
        }.maxByOrNull { (asset, _) ->
            LocalImageGenerationModelRegistry.imageGenerationSlotPriority(
                LocalImageGenerationModelRegistry.descriptorFor(asset)?.id,
            )
        }?.second
        ?.id
}

internal fun firstLocalImageEditConfig(
    localAssets: List<LocalModelAsset>,
    capabilities: com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities,
): LocalModelConfigurationId? {
    if (!LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED) {
        return null
    }
    return localAssets
        .asSequence()
        .flatMap { it.configurations.asSequence() }
        .firstOrNull { config ->
            ModelType.IMAGE_EDIT in config.defaultAssignments &&
                isLocalImageConfigEligible(
                    ModelType.IMAGE_EDIT,
                    config.id,
                    localAssets,
                    capabilities,
                )
        }?.id
}

internal fun firstMultimodalApi(apiAssets: List<ApiModelAsset>): ApiModelConfigurationId? =
    apiAssets
        .asSequence()
        .flatMap { it.configurations.asSequence() }
        .firstOrNull { it.isMultimodal }
        ?.id
