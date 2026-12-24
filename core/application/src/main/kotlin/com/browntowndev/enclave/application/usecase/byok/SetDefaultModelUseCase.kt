package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.application.usecase.download.VerifyModelPackCompletenessUseCase
import com.browntowndev.enclave.application.usecase.media.LocalStableDiffusionTargetResolver
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.media.GpuCapabilityPort
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.application.port.download.QnnModelDirectoryPort
import javax.inject.Inject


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
    /**
     * Assigns the sealed [target] to the [modelType] slot (ENC-1154 F3).
     *
     * The exactly-one-target invariant is carried by [DefaultModelTarget]
     * itself, so callers cannot pass a nullable-id bag. Per-slot validation
     * dispatches on the target variant in the implementation; expected
     * rejections are values ([SetDefaultModelOutcome.InvalidAssignment] and
     * siblings), never thrown exceptions.
     */
    open suspend operator fun invoke(
        modelType: ModelType,
        target: DefaultModelTarget,
    ): SetDefaultModelOutcome
}

class SetDefaultModelUseCaseImpl
    // ENC-943 (LongParameterList, 11 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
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
        private val qnnModelDirectoryPort: QnnModelDirectoryPort,
        private val enabledModelsGuard: EnabledModelsGuard,
        private val observeProvidedRoster: ObserveProvidedRosterUseCase,
    ) : SetDefaultModelUseCase {
        companion object {
            const val PACK_NOT_COMPLETE_MESSAGE =
                "Local image pack is not fully downloaded. Download all pack files from Local AI Models before assigning."
            const val IMG2IMG_ENCODER_MISSING_MESSAGE =
                "Local image edit requires vae_encoder.bin in the model pack."
        }

        private val apiValidator = SetDefaultApiTargetValidator(apiModelRepository = apiModelRepository)
        private val localValidator =
            SetDefaultLocalTargetValidator(
                gpuCapabilityPort = gpuCapabilityPort,
                localModelRepository = localModelRepository,
                capabilityPort = capabilityPort,
                localStableDiffusionTargetResolver = localStableDiffusionTargetResolver,
                resolveModelCatalog = resolveModelCatalog,
                verifyModelPackCompleteness = verifyModelPackCompleteness,
                hasImg2ImgCapability = qnnModelDirectoryPort::hasImg2ImgCapability,
            )
        private val packDecisionRecorder =
            SetDefaultPackDecisionRecorder(
                optionalPackDecisionPort = optionalPackDecisionPort,
                localModelRepository = localModelRepository,
                resolveModelCatalog = resolveModelCatalog,
            )

        override suspend fun invoke(
            modelType: ModelType,
            target: DefaultModelTarget,
        ): SetDefaultModelOutcome {
            if (target is DefaultModelTarget.Provided) {
                return assignProvidedTarget(modelType, target)
            }
            val rejection =
                when (target) {
                    is DefaultModelTarget.Api -> apiValidator.apiTargetOutcome(modelType, target.configId)
                    is DefaultModelTarget.Local -> localValidator.localTargetOutcome(modelType, target.configId)
                    is DefaultModelTarget.Tts -> ttsTargetOutcome(modelType)
                    is DefaultModelTarget.Media -> mediaTargetOutcome(modelType)
                    is DefaultModelTarget.LiveVoice -> liveVoiceTargetOutcome(modelType)
                }
            if (rejection != SetDefaultModelOutcome.Success) {
                if (rejection is SetDefaultModelOutcome.PackNotComplete && target is DefaultModelTarget.Local) {
                    packDecisionRecorder.clearDeclinedPackDecision(target.configId)
                }
                return rejection
            }

            defaultModelRepository.setDefault(modelType, target = target)
            if (target is DefaultModelTarget.Local) {
                packDecisionRecorder.recordChosenPackDecision(target.configId)
            }
            return SetDefaultModelOutcome.Success
        }

        private suspend fun assignProvidedTarget(
            modelType: ModelType,
            target: DefaultModelTarget.Provided,
        ): SetDefaultModelOutcome {
            // Membership is checked against the merged catalog
            // (ENC-1043): live rows when fetched, Remote Config roster
            // otherwise — the same snapshot settings and presets read.
            // One snapshot feeds both checks so a catalog landing
            // mid-validation cannot split membership from defaults.
            val snapshot = observeProvidedRoster.current()
            val staticRejection =
                providedStaticRejection(
                    modelType = modelType,
                    providedModelId = target.catalogId,
                    catalogModelIds = snapshot.roster.map { it.modelId }.toSet(),
                )
            if (staticRejection != SetDefaultModelOutcome.Success) {
                return staticRejection
            }
            return enabledModelsGuard.withLock {
                val allowlistRejection =
                    providedAllowlistRejection(
                        enabledModelsState = getState(),
                        providedModelId = target.catalogId,
                        defaultEnabledModelIds = snapshot.defaultEnabledModelIds,
                    )
                if (allowlistRejection != SetDefaultModelOutcome.Success) {
                    return@withLock allowlistRejection
                }
                defaultModelRepository.setDefault(modelType, target = target)
                SetDefaultModelOutcome.Success
            }
        }
    }
