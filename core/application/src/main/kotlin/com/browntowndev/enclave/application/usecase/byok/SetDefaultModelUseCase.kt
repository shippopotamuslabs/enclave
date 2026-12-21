package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.application.usecase.download.VerifyModelPackCompletenessUseCase
import com.browntowndev.enclave.application.usecase.media.LocalStableDiffusionTargetResolver
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.ProvidedModelCatalog
import com.browntowndev.enclave.domain.model.config.resolveDefaultModelTarget
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.resolveCatalogPackId
import com.browntowndev.enclave.domain.model.download.resolveOptionalPackId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilityPolicy
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationPaths
import com.browntowndev.enclave.domain.model.media.LocalStableDiffusionModelPolicy
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.media.GpuCapabilityPort
import com.browntowndev.enclave.application.port.media.LOCAL_IMAGE_GENERATION_UNSUPPORTED_MESSAGE
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import kotlinx.coroutines.CancellationException
import java.io.File
import javax.inject.Inject

private val CHAT_SLOT_TYPES = setOf(ModelType.MAIN, ModelType.THINKING)

/**
 * Chat slots a Provided catalog model may fill (ENC-1154): the General Chat
 * and Crew Mode slots the settings picker offers local/API chat models for.
 * Vision, TTS, Live Voice, and media slots stay out of scope.
 */
private val PROVIDED_CHAT_SLOT_TYPES =
    setOf(
        ModelType.FAST,
        ModelType.THINKING,
        ModelType.MAIN,
        ModelType.DRAFT_ONE,
        ModelType.DRAFT_TWO,
        ModelType.FINAL_SYNTHESIS,
    )

/**
 * Typed outcome of [SetDefaultModelUseCase]. Expected rejections are values,
 * never thrown exceptions (ENC-273); [VerificationFailed] carries the original
 * throwable from the catalog/completeness verification that could not run.
 */
sealed interface SetDefaultModelOutcome {
    data object Success : SetDefaultModelOutcome

    data class InvalidAssignment(
        val message: String,
    ) : SetDefaultModelOutcome

    data class MissingApiConfiguration(
        val message: String,
    ) : SetDefaultModelOutcome

    data class MissingApiCredentials(
        val message: String,
    ) : SetDefaultModelOutcome

    data class UnsupportedProvider(
        val message: String,
    ) : SetDefaultModelOutcome

    data class MissingLocalModel(
        val message: String,
    ) : SetDefaultModelOutcome

    data class UnsupportedLocalModel(
        val message: String,
    ) : SetDefaultModelOutcome

    data class PackNotComplete(
        val message: String,
    ) : SetDefaultModelOutcome

    data class VerificationFailed(
        val cause: Throwable,
    ) : SetDefaultModelOutcome
}

/**
 * The throwable representing this outcome for boundary callers that still
 * surface failures through an exception handler: an [IllegalArgumentException]
 * carrying the rejection message, or the original [VerificationFailed.cause].
 * `null` for [SetDefaultModelOutcome.Success].
 */
fun SetDefaultModelOutcome.failureOrNull(): Throwable? =
    when (this) {
        SetDefaultModelOutcome.Success -> null
        is SetDefaultModelOutcome.VerificationFailed -> cause
        is SetDefaultModelOutcome.InvalidAssignment -> IllegalArgumentException(message)
        is SetDefaultModelOutcome.MissingApiConfiguration -> IllegalArgumentException(message)
        is SetDefaultModelOutcome.MissingApiCredentials -> IllegalArgumentException(message)
        is SetDefaultModelOutcome.UnsupportedProvider -> IllegalArgumentException(message)
        is SetDefaultModelOutcome.MissingLocalModel -> IllegalArgumentException(message)
        is SetDefaultModelOutcome.UnsupportedLocalModel -> IllegalArgumentException(message)
        is SetDefaultModelOutcome.PackNotComplete -> IllegalArgumentException(message)
    }

interface SetDefaultModelUseCase {
    open suspend operator fun invoke(
        modelType: ModelType,
        localConfigId: LocalModelConfigurationId?,
        apiConfigId: ApiModelConfigurationId?,
        ttsProviderId: TtsProviderId? = null,
        mediaProviderId: MediaProviderId? = null,
        liveVoiceProviderId: LiveVoiceProviderId? = null,
        providedModelId: String? = null,
    ): SetDefaultModelOutcome
}

class SetDefaultModelUseCaseImpl
    @Inject
    constructor(
        private val defaultModelRepository: DefaultModelPort,
        private val apiModelRepository: ApiModelPort,
        private val localModelRepository: LocalModelPort,
        private val verifyModelPackCompleteness: VerifyModelPackCompletenessUseCase,
        private val resolveModelCatalog: ResolveModelCatalogUseCase,
        private val gpuCapabilityPort: GpuCapabilityPort,
        private val capabilityPort: LocalImageGenerationCapabilityPort,
        private val localStableDiffusionTargetResolver: LocalStableDiffusionTargetResolver,
        private val optionalPackDecisionPort: OptionalPackDecisionPort,
    ) : SetDefaultModelUseCase {
        companion object {
            const val PACK_NOT_COMPLETE_MESSAGE =
                "Local image pack is not fully downloaded. Download all pack files from Local AI Models before assigning."
            const val IMG2IMG_ENCODER_MISSING_MESSAGE =
                "Local image edit requires vae_encoder.bin in the model pack."
        }

        override suspend fun invoke(
            modelType: ModelType,
            localConfigId: LocalModelConfigurationId?,
            apiConfigId: ApiModelConfigurationId?,
            ttsProviderId: TtsProviderId?,
            mediaProviderId: MediaProviderId?,
            liveVoiceProviderId: LiveVoiceProviderId?,
            providedModelId: String?,
        ): SetDefaultModelOutcome {
            val providedRejection = providedAssignmentRejection(modelType, providedModelId)
            if (providedRejection != null) return providedRejection
            if (providedModelId != null &&
                listOfNotNull(localConfigId, apiConfigId, ttsProviderId, mediaProviderId, liveVoiceProviderId).isNotEmpty()
            ) {
                return SetDefaultModelOutcome.InvalidAssignment(
                    "Provided model cannot be assigned beside another model.",
                )
            }
            val rejection =
                when {
                    modelType in CHAT_SLOT_TYPES && apiConfigId != null ->
                        chatSlotOutcome(apiConfigId)
                    modelType == ModelType.VISION ->
                        visionSlotOutcome(localConfigId, apiConfigId)
                    modelType == ModelType.TTS ->
                        ttsSlotOutcome(localConfigId, apiConfigId, ttsProviderId, mediaProviderId, liveVoiceProviderId)
                    modelType == ModelType.LIVE_VOICE ->
                        liveVoiceSlotOutcome(localConfigId, apiConfigId, ttsProviderId, mediaProviderId, liveVoiceProviderId)
                    modelType == ModelType.IMAGE_GENERATION ->
                        imageSlotOutcome(
                            slotLabel = "Image generation",
                            localConfigId = localConfigId,
                            apiConfigId = apiConfigId,
                            ttsProviderId = ttsProviderId,
                            mediaProviderId = mediaProviderId,
                            requireImg2ImgEncoder = false,
                        )
                    modelType == ModelType.IMAGE_EDIT ->
                        imageSlotOutcome(
                            slotLabel = "Image edit",
                            localConfigId = localConfigId,
                            apiConfigId = apiConfigId,
                            ttsProviderId = ttsProviderId,
                            mediaProviderId = mediaProviderId,
                            requireImg2ImgEncoder = true,
                        )
                    modelType == ModelType.VIDEO_GENERATION ||
                        modelType == ModelType.MUSIC_GENERATION ->
                        mediaSlotOutcome(localConfigId, apiConfigId, ttsProviderId, mediaProviderId)
                    else -> SetDefaultModelOutcome.Success
                }
            if (rejection != SetDefaultModelOutcome.Success) {
                if (rejection is SetDefaultModelOutcome.PackNotComplete && localConfigId != null) {
                    clearDeclinedPackDecision(localConfigId)
                }
                return rejection
            }

            // Slot validation above has already rejected invalid shapes; the
            // sealed target is resolved once, here at the port boundary.
            defaultModelRepository.setDefault(
                modelType,
                target =
                    resolveDefaultModelTarget(
                        localConfigId = localConfigId,
                        apiConfigId = apiConfigId,
                        ttsProviderId = ttsProviderId,
                        mediaProviderId = mediaProviderId,
                        liveVoiceProviderId = liveVoiceProviderId,
                        providedModelId = providedModelId,
                    ),
            )
            if (localConfigId != null) {
                recordChosenPackDecision(localConfigId)
            }
            return SetDefaultModelOutcome.Success
        }

        private fun providedAssignmentRejection(
            modelType: ModelType,
            providedModelId: String?,
        ): SetDefaultModelOutcome.InvalidAssignment? {
            if (providedModelId == null) return null
            if (modelType !in PROVIDED_CHAT_SLOT_TYPES) {
                return SetDefaultModelOutcome.InvalidAssignment(
                    "Provided models can only be assigned to chat slots.",
                )
            }
            if (ProvidedModelCatalog.findByModelId(providedModelId) == null) {
                return SetDefaultModelOutcome.InvalidAssignment(
                    "Provided model '$providedModelId' is not in the available catalog.",
                )
            }
            return null
        }

        private suspend fun recordChosenPackDecision(localConfigId: LocalModelConfigurationId) {
            val packId = resolveOptionalPackIdForConfig(localConfigId) ?: return
            suspendRunCatching {
                optionalPackDecisionPort.setDecision(packId, OptionalPackDecision.CHOSEN)
            }
        }

        private suspend fun clearDeclinedPackDecision(localConfigId: LocalModelConfigurationId) {
            val packId = resolveOptionalPackIdForConfig(localConfigId) ?: return
            suspendRunCatching {
                if (optionalPackDecisionPort.getDecision(packId) == OptionalPackDecision.DECLINED) {
                    optionalPackDecisionPort.setDecision(packId, OptionalPackDecision.NOT_CHOSEN)
                }
            }
        }

        private suspend fun resolveOptionalPackIdForConfig(localConfigId: LocalModelConfigurationId): String? {
            val asset = localModelRepository.getAssetByConfigId(localConfigId) ?: return null
            if (asset.metadata.requirement.isEssential) return null
            return resolveOptionalPackId(asset, resolveModelCatalog().getOrNull())
        }

        private suspend fun chatSlotOutcome(apiConfigId: ApiModelConfigurationId): SetDefaultModelOutcome {
            val config =
                apiModelRepository.getConfigurationById(apiConfigId)
                    ?: return SetDefaultModelOutcome.MissingApiConfiguration(
                        "Chat slot requires a valid API model configuration.",
                    )
            val credentials =
                apiModelRepository.getCredentialsById(config.apiCredentialsId)
                    ?: return SetDefaultModelOutcome.MissingApiCredentials(
                        "Chat slot requires valid API credentials.",
                    )
            return if (credentials.provider.supportsChat) {
                SetDefaultModelOutcome.Success
            } else {
                SetDefaultModelOutcome.UnsupportedProvider("'${credentials.provider.name}' does not support chat.")
            }
        }

        private suspend fun visionSlotOutcome(
            localConfigId: LocalModelConfigurationId?,
            apiConfigId: ApiModelConfigurationId?,
        ): SetDefaultModelOutcome =
            when {
                localConfigId != null ->
                    SetDefaultModelOutcome.InvalidAssignment("Vision slot is API-only.")
                apiConfigId == null ->
                    SetDefaultModelOutcome.InvalidAssignment("Vision slot requires an API model assignment.")
                else -> visionApiConfigOutcome(apiConfigId)
            }

        private suspend fun visionApiConfigOutcome(apiConfigId: ApiModelConfigurationId): SetDefaultModelOutcome {
            val config =
                apiModelRepository.getConfigurationById(apiConfigId)
                    ?: return SetDefaultModelOutcome.MissingApiConfiguration(
                        "Vision slot requires a valid API model configuration.",
                    )
            val credentials =
                apiModelRepository.getCredentialsById(config.apiCredentialsId)
                    ?: return SetDefaultModelOutcome.MissingApiCredentials(
                        "Vision slot requires valid API credentials.",
                    )
            return when {
                !credentials.provider.supportsChat ->
                    SetDefaultModelOutcome.UnsupportedProvider("'${credentials.provider.name}' does not support vision.")
                !config.isMultimodal ->
                    SetDefaultModelOutcome.UnsupportedProvider("Vision slot requires a multimodal API model.")
                else -> SetDefaultModelOutcome.Success
            }
        }

        private fun ttsSlotOutcome(
            localConfigId: LocalModelConfigurationId?,
            apiConfigId: ApiModelConfigurationId?,
            ttsProviderId: TtsProviderId?,
            mediaProviderId: MediaProviderId?,
            liveVoiceProviderId: LiveVoiceProviderId?,
        ): SetDefaultModelOutcome =
            when {
                localConfigId != null || apiConfigId != null || mediaProviderId != null || liveVoiceProviderId != null ->
                    SetDefaultModelOutcome.InvalidAssignment("TTS slot is TTS-only.")
                ttsProviderId == null ->
                    SetDefaultModelOutcome.InvalidAssignment("TTS slot requires a TTS provider assignment.")
                else -> SetDefaultModelOutcome.Success
            }

        private fun liveVoiceSlotOutcome(
            localConfigId: LocalModelConfigurationId?,
            apiConfigId: ApiModelConfigurationId?,
            ttsProviderId: TtsProviderId?,
            mediaProviderId: MediaProviderId?,
            liveVoiceProviderId: LiveVoiceProviderId?,
        ): SetDefaultModelOutcome =
            when {
                localConfigId != null || apiConfigId != null || ttsProviderId != null || mediaProviderId != null ->
                    SetDefaultModelOutcome.InvalidAssignment("Live Voice slot is LIVE_VOICE-only.")
                liveVoiceProviderId == null ->
                    SetDefaultModelOutcome.InvalidAssignment("Live Voice slot requires a Live Voice provider assignment.")
                else -> SetDefaultModelOutcome.Success
            }

        private fun mediaSlotOutcome(
            localConfigId: LocalModelConfigurationId?,
            apiConfigId: ApiModelConfigurationId?,
            ttsProviderId: TtsProviderId?,
            mediaProviderId: MediaProviderId?,
        ): SetDefaultModelOutcome =
            when {
                localConfigId != null || apiConfigId != null || ttsProviderId != null ->
                    SetDefaultModelOutcome.InvalidAssignment("Media generation slots are Media-only.")
                mediaProviderId == null ->
                    SetDefaultModelOutcome.InvalidAssignment("Media generation slot requires a media provider assignment.")
                else -> SetDefaultModelOutcome.Success
            }

        private suspend fun imageSlotOutcome(
            slotLabel: String,
            localConfigId: LocalModelConfigurationId?,
            apiConfigId: ApiModelConfigurationId?,
            ttsProviderId: TtsProviderId?,
            mediaProviderId: MediaProviderId?,
            requireImg2ImgEncoder: Boolean,
        ): SetDefaultModelOutcome {
            val shapeRejection =
                when {
                    apiConfigId != null || ttsProviderId != null ->
                        SetDefaultModelOutcome.InvalidAssignment(
                            "$slotLabel slot accepts a local model or a media provider.",
                        )
                    localConfigId == null && mediaProviderId == null ->
                        SetDefaultModelOutcome.InvalidAssignment(
                            "$slotLabel slot requires a local model or a media provider assignment.",
                        )
                    localConfigId != null && mediaProviderId != null ->
                        SetDefaultModelOutcome.InvalidAssignment(
                            "$slotLabel slot cannot assign both a local model and a media provider.",
                        )
                    else -> null
                }
            if (shapeRejection != null) return shapeRejection
            if (localConfigId == null) return SetDefaultModelOutcome.Success
            return localImageAssignmentOutcome(
                slotLabel = slotLabel,
                localConfigId = localConfigId,
                requireImg2ImgEncoder = requireImg2ImgEncoder,
            )
        }

        private suspend fun localImageAssignmentOutcome(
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

        private suspend fun packAndEncoderOutcome(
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
            return if (LocalImageGenerationPaths.hasImg2ImgCapability(File(launchDir))) {
                SetDefaultModelOutcome.Success
            } else {
                SetDefaultModelOutcome.UnsupportedLocalModel(IMG2IMG_ENCODER_MISSING_MESSAGE)
            }
        }

        private suspend fun imagePackCompletenessOutcome(asset: LocalModelAsset): SetDefaultModelOutcome {
            val packId =
                resolveCatalogPackId(asset, catalog = null)
                    ?: resolveCatalogPackId(
                        asset,
                        resolveModelCatalog().getOrElse { return SetDefaultModelOutcome.VerificationFailed(it) },
                    )
                    ?: return SetDefaultModelOutcome.Success
            return verifyPackOutcome(packId)
        }

        private suspend fun verifyPackOutcome(packId: String): SetDefaultModelOutcome {
            val completeness =
                verifyModelPackCompleteness(packId).getOrElse {
                    return SetDefaultModelOutcome.VerificationFailed(it)
                }
            return if (completeness.isComplete) {
                SetDefaultModelOutcome.Success
            } else {
                SetDefaultModelOutcome.PackNotComplete(PACK_NOT_COMPLETE_MESSAGE)
            }
        }

        private fun localImageCapabilityOutcome(asset: LocalModelAsset): SetDefaultModelOutcome {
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
