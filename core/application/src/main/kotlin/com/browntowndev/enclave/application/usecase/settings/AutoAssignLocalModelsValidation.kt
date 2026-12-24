package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import com.browntowndev.enclave.application.port.media.LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED
import kotlinx.coroutines.flow.first

// ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal fun isAssignmentValid(
    assignment: DefaultModelAssignment,
    localAssets: List<LocalModelAsset>,
    apiAssets: List<ApiModelAsset>,
    ttsProviders: List<TtsProviderAsset>,
    mediaProviders: List<MediaProviderAsset>,
    capabilities: com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities,
    providedRosterModelIds: Set<String>,
): Boolean {
    if (isLocalImageGenerationDisabled(assignment)) {
        return false
    }
    // No live-voice provider list is fetched here, so an existing
    // live-voice assignment cannot be proven dangling; leave it untouched.
    val liveVoiceExists = assignment.liveVoiceProviderId != null
    return hasLocalAssignment(
        assignment = assignment,
        localAssets = localAssets,
        capabilities = capabilities,
    ) ||
        hasApiAssignment(
            assignment = assignment,
            apiAssets = apiAssets,
        ) ||
        hasTtsAssignment(
            assignment = assignment,
            ttsProviders = ttsProviders,
        ) ||
        hasMediaAssignment(
            assignment = assignment,
            mediaProviders = mediaProviders,
        ) ||
        liveVoiceExists ||
        isProvidedAssignmentValid(assignment, providedRosterModelIds)
}

/** Whether the assignment's local config still exists and is image-eligible. */
internal fun hasLocalAssignment(
    assignment: DefaultModelAssignment,
    localAssets: List<LocalModelAsset>,
    capabilities: com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities,
): Boolean {
    val id = assignment.localConfigId ?: return false
    return localAssets.any { asset -> asset.configurations.any { it.id == id } } &&
        isLocalImageConfigEligible(
            modelType = assignment.modelType,
            configId = id,
            localAssets = localAssets,
            capabilities = capabilities,
        )
}

/** Whether the assignment's API config still exists in the API assets. */
internal fun hasApiAssignment(
    assignment: DefaultModelAssignment,
    apiAssets: List<ApiModelAsset>,
): Boolean {
    val id = assignment.apiConfigId ?: return false
    return apiAssets.any { asset -> asset.configurations.any { it.id == id } }
}

/** Whether the assignment's TTS provider still exists. */
internal fun hasTtsAssignment(
    assignment: DefaultModelAssignment,
    ttsProviders: List<TtsProviderAsset>,
): Boolean {
    val id = assignment.ttsProviderId ?: return false
    return ttsProviders.any { it.id == id }
}

/** Whether the assignment's media provider still exists. */
internal fun hasMediaAssignment(
    assignment: DefaultModelAssignment,
    mediaProviders: List<MediaProviderAsset>,
): Boolean {
    val id = assignment.mediaProviderId ?: return false
    return mediaProviders.any { it.id == id }
}

/**
 * Whether the assignment is a valid Provided assignment (source=PROVIDED,
 * catalog membership, Provided-eligible chat slot); such assignments stay
 * untouched (F1) instead of being overwritten by the first local/API candidate.
 */
internal fun isProvidedAssignmentValid(
    assignment: DefaultModelAssignment,
    providedRosterModelIds: Set<String>,
): Boolean =
    assignment.source == com.browntowndev.enclave.domain.model.inference.ModelSource.PROVIDED &&
        assignment.modelType.isProvidedEligible &&
        assignment.providedModelId in providedRosterModelIds

/** Whether a local IMAGE_GENERATION assignment is invalidated by the feature being disabled. */
internal fun isLocalImageGenerationDisabled(assignment: DefaultModelAssignment): Boolean =
    assignment.modelType == ModelType.IMAGE_GENERATION &&
        assignment.localConfigId != null &&
        !LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED

internal fun isLocalImageConfigEligible(
    modelType: ModelType,
    configId: LocalModelConfigurationId,
    localAssets: List<LocalModelAsset>,
    capabilities: com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities,
): Boolean {
    if (modelType != ModelType.IMAGE_GENERATION && modelType != ModelType.IMAGE_EDIT) {
        return true
    }
    val asset =
        localAssets.firstOrNull { candidate ->
            candidate.configurations.any { it.id == configId }
        } ?: return false
    val modelId = LocalImageGenerationModelRegistry.descriptorFor(asset)?.id ?: return true
    return when (modelId) {
        LocalImageGenerationModelId.SD15_QNN ->
            capabilities.sd15NpuSupported == LocalImageGenTriState.YES
        LocalImageGenerationModelId.SD15_CPU ->
            capabilities.sd15CpuSupported == LocalImageGenTriState.YES
        LocalImageGenerationModelId.SDXL_QNN ->
            capabilities.sdxlNpuSupported == LocalImageGenTriState.YES
        LocalImageGenerationModelId.JUGGERNAUT_XL_QNN ->
            capabilities.juggernautXlNpuSupported == LocalImageGenTriState.YES
    }
}
