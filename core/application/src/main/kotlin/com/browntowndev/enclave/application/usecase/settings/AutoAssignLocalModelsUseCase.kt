package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCase
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.media.GetMediaProvidersUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelAssetsUseCase
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.ProvidedModelCatalog
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import com.browntowndev.enclave.application.port.media.LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * Ensures every [ModelType] slot ends up referencing an entity that still exists. Runs on
 * logout so guest mode keeps working with whatever local/API/TTS/media assets remain on
 * the device. Slots with a still-valid assignment are untouched; dangling or empty slots
 * are filled from the first available candidate, preferring local configs over API for
 * text slots. Slots with no viable candidate are left as-is.
 */
open class AutoAssignLocalModelsUseCase
    @Inject
    constructor(
        private val getLocalModelAssetsUseCase: GetLocalModelAssetsUseCase,
        private val getDefaultModelsUseCase: GetDefaultModelsUseCase,
        private val setDefaultModelUseCase: SetDefaultModelUseCase,
        private val getApiModelAssetsUseCase: GetApiModelAssetsUseCase,
        private val getTtsProvidersUseCase: GetTtsProvidersUseCase,
        private val getMediaProvidersUseCase: GetMediaProvidersUseCase,
        private val capabilityPort: LocalImageGenerationCapabilityPort,
    ) {
        open suspend operator fun invoke() {
            val currentAssignments = getDefaultModelsUseCase().first().associateBy { it.modelType }
            val localAssets = getLocalModelAssetsUseCase().first()
            val apiAssets = getApiModelAssetsUseCase().first()
            val ttsProviders = getTtsProvidersUseCase().first()
            val mediaProviders = getMediaProvidersUseCase().first()
            val capabilities = capabilityPort.getCapabilities()

            ModelType.entries
                .filter { it != ModelType.UNASSIGNED }
                .forEach { modelType ->
                    val existing = currentAssignments[modelType]
                    if (
                        existing != null &&
                        isAssignmentValid(
                            existing,
                            localAssets,
                            apiAssets,
                            ttsProviders,
                            mediaProviders,
                            capabilities,
                        )
                    ) {
                        return@forEach
                    }
                    val candidate =
                        pickCandidate(
                            modelType,
                            localAssets,
                            apiAssets,
                            ttsProviders,
                            mediaProviders,
                            capabilities,
                        ) ?: return@forEach
                    // A rejected candidate leaves the slot as-is; later slots still run.
                    setDefaultModelUseCase(
                        modelType = modelType,
                        target = candidate,
                    )
                }
        }

        private fun isAssignmentValid(
            assignment: DefaultModelAssignment,
            localAssets: List<LocalModelAsset>,
            apiAssets: List<ApiModelAsset>,
            ttsProviders: List<TtsProviderAsset>,
            mediaProviders: List<MediaProviderAsset>,
            capabilities: com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities,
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
                isProvidedAssignmentValid(assignment)
        }

        /** Whether the assignment's local config still exists and is image-eligible. */
        private fun hasLocalAssignment(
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
        private fun hasApiAssignment(
            assignment: DefaultModelAssignment,
            apiAssets: List<ApiModelAsset>,
        ): Boolean {
            val id = assignment.apiConfigId ?: return false
            return apiAssets.any { asset -> asset.configurations.any { it.id == id } }
        }

        /** Whether the assignment's TTS provider still exists. */
        private fun hasTtsAssignment(
            assignment: DefaultModelAssignment,
            ttsProviders: List<TtsProviderAsset>,
        ): Boolean {
            val id = assignment.ttsProviderId ?: return false
            return ttsProviders.any { it.id == id }
        }

        /** Whether the assignment's media provider still exists. */
        private fun hasMediaAssignment(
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
        private fun isProvidedAssignmentValid(assignment: DefaultModelAssignment): Boolean =
            assignment.source == com.browntowndev.enclave.domain.model.inference.ModelSource.PROVIDED &&
                assignment.modelType.isProvidedEligible &&
                ProvidedModelCatalog.findByModelId(assignment.providedModelId) != null

        /** Whether a local IMAGE_GENERATION assignment is invalidated by the feature being disabled. */
        private fun isLocalImageGenerationDisabled(assignment: DefaultModelAssignment): Boolean =
            assignment.modelType == ModelType.IMAGE_GENERATION &&
                assignment.localConfigId != null &&
                !LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED

        private fun pickCandidate(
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
        private fun pickVisionCandidate(apiAssets: List<ApiModelAsset>): DefaultModelTarget? =
            firstMultimodalApi(apiAssets)?.let { DefaultModelTarget.Api(it) }

        /** TTS picks the first TTS provider. */
        private fun pickTtsCandidate(ttsProviders: List<TtsProviderAsset>): DefaultModelTarget? =
            ttsProviders.firstOrNull()?.id?.let { DefaultModelTarget.Tts(it) }

        /** Image slots prefer the local config, falling back to the first IMAGE media provider. */
        private fun pickImageSlotCandidate(
            localConfigId: LocalModelConfigurationId?,
            mediaProviders: List<MediaProviderAsset>,
        ): DefaultModelTarget? =
            localConfigId?.let { DefaultModelTarget.Local(it) }
                ?: pickMediaCandidate(
                    mediaProviders = mediaProviders,
                    capability = MediaCapability.IMAGE,
                )

        /** Media slots pick the first provider offering [capability]. */
        private fun pickMediaCandidate(
            mediaProviders: List<MediaProviderAsset>,
            capability: MediaCapability,
        ): DefaultModelTarget? =
            mediaProviders
                .firstOrNull { it.capability == capability }
                ?.id
                ?.let { DefaultModelTarget.Media(it) }

        private fun firstTextCandidate(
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

        private fun firstLocalImageGenerationConfig(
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

        private fun firstLocalImageEditConfig(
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

        private fun isLocalImageConfigEligible(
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

        private fun firstMultimodalApi(apiAssets: List<ApiModelAsset>): ApiModelConfigurationId? =
            apiAssets
                .asSequence()
                .flatMap { it.configurations.asSequence() }
                .firstOrNull { it.isMultimodal }
                ?.id

    }
