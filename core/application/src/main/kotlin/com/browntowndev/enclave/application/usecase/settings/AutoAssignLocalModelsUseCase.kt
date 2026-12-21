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
            val localExists =
                assignment.localConfigId?.let { id ->
                    localAssets.any { asset -> asset.configurations.any { it.id == id } } &&
                        isLocalImageConfigEligible(assignment.modelType, id, localAssets, capabilities)
                } ?: false
            val apiExists =
                assignment.apiConfigId?.let { id ->
                    apiAssets.any { asset -> asset.configurations.any { it.id == id } }
                } ?: false
            val ttsExists = assignment.ttsProviderId?.let { id -> ttsProviders.any { it.id == id } } ?: false
            val mediaExists = assignment.mediaProviderId?.let { id -> mediaProviders.any { it.id == id } } ?: false
            // No live-voice provider list is fetched here, so an existing
            // live-voice assignment cannot be proven dangling; leave it untouched.
            val liveVoiceExists = assignment.liveVoiceProviderId != null
            // A valid Provided assignment (source=PROVIDED, catalog membership,
            // Provided-eligible chat slot) is still-valid and stays untouched (F1);
            // without this it was always invalid and got overwritten by the
            // first local/API candidate.
            val providedExists =
                assignment.source == com.browntowndev.enclave.domain.model.inference.ModelSource.PROVIDED &&
                    assignment.modelType.isProvidedEligible &&
                    ProvidedModelCatalog.findByModelId(assignment.providedModelId) != null
            val localImageGenerationDisabled =
                assignment.modelType == ModelType.IMAGE_GENERATION &&
                    assignment.localConfigId != null &&
                    !LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED
            if (localImageGenerationDisabled) {
                return false
            }
            return localExists || apiExists || ttsExists || mediaExists || liveVoiceExists || providedExists
        }

        private fun pickCandidate(
            modelType: ModelType,
            localAssets: List<LocalModelAsset>,
            apiAssets: List<ApiModelAsset>,
            ttsProviders: List<TtsProviderAsset>,
            mediaProviders: List<MediaProviderAsset>,
            capabilities: com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities,
         ): DefaultModelTarget? =
            when (modelType) {
                ModelType.VISION -> firstMultimodalApi(apiAssets)?.let { DefaultModelTarget.Api(it) }
                ModelType.TTS -> ttsProviders.firstOrNull()?.id?.let { DefaultModelTarget.Tts(it) }
                ModelType.IMAGE_GENERATION ->
                    firstLocalImageGenerationConfig(localAssets, capabilities)?.let { DefaultModelTarget.Local(it) }
                        ?: mediaProviders.firstOrNull { it.capability == MediaCapability.IMAGE }?.id?.let {
                            DefaultModelTarget.Media(it)
                        }
                ModelType.IMAGE_EDIT ->
                    firstLocalImageEditConfig(localAssets, capabilities)?.let { DefaultModelTarget.Local(it) }
                        ?: mediaProviders.firstOrNull { it.capability == MediaCapability.IMAGE }?.id?.let {
                            DefaultModelTarget.Media(it)
                        }
                ModelType.VIDEO_GENERATION, ModelType.IMAGE_TO_VIDEO ->
                    mediaProviders.firstOrNull { it.capability == MediaCapability.VIDEO }?.id?.let {
                        DefaultModelTarget.Media(it)
                    }
                ModelType.MUSIC_GENERATION ->
                    mediaProviders.firstOrNull { it.capability == MediaCapability.MUSIC }?.id?.let {
                        DefaultModelTarget.Media(it)
                    }
                ModelType.UNASSIGNED -> null
                else -> firstTextCandidate(localAssets, apiAssets)
            }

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
