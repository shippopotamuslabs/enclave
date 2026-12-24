package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.application.usecase.download.VerifyModelPackCompletenessUseCase
import com.browntowndev.enclave.application.usecase.media.LocalStableDiffusionTargetResolver
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.download.resolveCatalogPackId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilityPolicy
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import com.browntowndev.enclave.domain.model.media.LocalStableDiffusionModelPolicy
import com.browntowndev.enclave.application.port.media.GpuCapabilityPort
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.application.port.media.LOCAL_IMAGE_GENERATION_UNSUPPORTED_MESSAGE
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import kotlinx.coroutines.CancellationException

// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class SetDefaultLocalTargetValidator(
    private val gpuCapabilityPort: GpuCapabilityPort,
    private val localModelRepository: LocalModelPort,
    private val capabilityPort: LocalImageGenerationCapabilityPort,
    private val localStableDiffusionTargetResolver: LocalStableDiffusionTargetResolver,
    private val resolveModelCatalog: ResolveModelCatalogUseCase,
    private val verifyModelPackCompleteness: VerifyModelPackCompletenessUseCase,
    private val hasImg2ImgCapability: (DownloadedModelPath) -> Boolean,
) {
    internal suspend fun localTargetOutcome(
        modelType: ModelType,
        localConfigId: LocalModelConfigurationId,
    ): SetDefaultModelOutcome =
        when (modelType) {
            // ENC-654: Fast/Thinking slots no longer accept new assignments.
            ModelType.FAST, ModelType.THINKING ->
                SetDefaultModelOutcome.InvalidAssignment(
                    "Fast and Thinking slots are deprecated; assign to the Default slot.",
                )
            ModelType.VISION -> SetDefaultModelOutcome.InvalidAssignment("Vision slot is API-only.")
            ModelType.TTS -> SetDefaultModelOutcome.InvalidAssignment("TTS slot is TTS-only.")
            ModelType.LIVE_VOICE ->
                SetDefaultModelOutcome.InvalidAssignment("Live Voice slot is LIVE_VOICE-only.")
            ModelType.IMAGE_GENERATION ->
                localImageAssignmentOutcome(
                    slotLabel = "Image generation",
                    localConfigId = localConfigId,
                    requireImg2ImgEncoder = false,
                )
            ModelType.IMAGE_EDIT ->
                localImageAssignmentOutcome(
                    slotLabel = "Image edit",
                    localConfigId = localConfigId,
                    requireImg2ImgEncoder = true,
                )
            ModelType.VIDEO_GENERATION, ModelType.MUSIC_GENERATION ->
                SetDefaultModelOutcome.InvalidAssignment("Media generation slots are Media-only.")
            else -> SetDefaultModelOutcome.Success
        }

    internal suspend fun localImageAssignmentOutcome(
        slotLabel: String,
        localConfigId: LocalModelConfigurationId,
        requireImg2ImgEncoder: Boolean,
    ): SetDefaultModelOutcome {
        if (!gpuCapabilityPort.isLocalImageGenerationSupported()) {
            return SetDefaultModelOutcome.UnsupportedLocalModel(LOCAL_IMAGE_GENERATION_UNSUPPORTED_MESSAGE)
        }
        val asset =
            localModelRepository.getAssetByConfigId(localConfigId)
                ?: return SetDefaultModelOutcome.MissingLocalModel(
                    "$slotLabel slot requires a registered local model configuration.",
                )
        if (!LocalStableDiffusionModelPolicy.supports(asset)) {
            return SetDefaultModelOutcome.UnsupportedLocalModel(
                "$slotLabel slot requires a supported local diffusion model.",
            )
        }
        val capabilityOutcome = localImageCapabilityOutcome(asset)
        if (capabilityOutcome != SetDefaultModelOutcome.Success) return capabilityOutcome
        return packAndEncoderOutcome(
            asset = asset,
            localConfigId = localConfigId,
            requireImg2ImgEncoder = requireImg2ImgEncoder,
        )
    }

    internal suspend fun packAndEncoderOutcome(
        asset: LocalModelAsset,
        localConfigId: LocalModelConfigurationId,
        requireImg2ImgEncoder: Boolean,
    ): SetDefaultModelOutcome {
        val packOutcome = imagePackCompletenessOutcome(asset)
        if (packOutcome != SetDefaultModelOutcome.Success) return packOutcome
        if (!requireImg2ImgEncoder) return SetDefaultModelOutcome.Success
        val launchDir =
            try {
                localStableDiffusionTargetResolver.resolveLaunchDir(localConfigId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                return SetDefaultModelOutcome.UnsupportedLocalModel(e.message.orEmpty())
            } catch (e: IllegalArgumentException) {
                return SetDefaultModelOutcome.UnsupportedLocalModel(e.message.orEmpty())
            }
        return if (hasImg2ImgCapability(launchDir)) {
            SetDefaultModelOutcome.Success
        } else {
            SetDefaultModelOutcome.UnsupportedLocalModel(SetDefaultModelUseCaseImpl.IMG2IMG_ENCODER_MISSING_MESSAGE)
        }
    }

    internal suspend fun imagePackCompletenessOutcome(asset: LocalModelAsset): SetDefaultModelOutcome {
        val packId =
            resolveCatalogPackId(asset, catalog = null)
                ?: resolveCatalogPackId(
                    asset,
                    resolveModelCatalog().getOrElse { return SetDefaultModelOutcome.VerificationFailed(it) },
                )
                ?: return SetDefaultModelOutcome.Success
        return verifyPackOutcome(packId)
    }

    internal suspend fun verifyPackOutcome(packId: String): SetDefaultModelOutcome {
        val completeness =
            verifyModelPackCompleteness(packId).getOrElse {
                return SetDefaultModelOutcome.VerificationFailed(it)
            }
        return if (completeness.isComplete) {
            SetDefaultModelOutcome.Success
        } else {
            SetDefaultModelOutcome.PackNotComplete(SetDefaultModelUseCaseImpl.PACK_NOT_COMPLETE_MESSAGE)
        }
    }

    internal fun localImageCapabilityOutcome(asset: LocalModelAsset): SetDefaultModelOutcome {
        val modelId = LocalImageGenerationModelRegistry.descriptorFor(asset)?.id ?: return SetDefaultModelOutcome.Success
        if (modelId != LocalImageGenerationModelId.SDXL_QNN &&
            modelId != LocalImageGenerationModelId.JUGGERNAUT_XL_QNN
        ) {
            return SetDefaultModelOutcome.Success
        }
        val capabilities = capabilityPort.getCapabilities()
        val supported =
            when (modelId) {
                LocalImageGenerationModelId.SDXL_QNN ->
                    capabilities.sdxlNpuSupported == LocalImageGenTriState.YES
                LocalImageGenerationModelId.JUGGERNAUT_XL_QNN ->
                    capabilities.juggernautXlNpuSupported == LocalImageGenTriState.YES
                else -> true
            }
        if (supported) return SetDefaultModelOutcome.Success
        val reason =
            capabilities.disabledReasonsByModelId[modelId]
                ?: LocalImageGenerationCapabilityPolicy.SDXL_BLOCKED_REASON
        return SetDefaultModelOutcome.UnsupportedLocalModel(reason)
    }
}
