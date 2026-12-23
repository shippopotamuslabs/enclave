package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedModelCatalog
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Catalog membership is validated here in the use case, not in
 * [DefaultModelTarget.Provided]'s init: the domain target only owns
 * the non-blank shape invariant, while membership is a catalog rule.
 * Validating at construction would also break deriving targets from
 * stored assignments whose catalog entry has since been removed.
 */
internal suspend fun providedAssignmentRejection(
    modelType: ModelType,
    providedModelId: String,
    enabledStateProvider: suspend () -> EnabledModelsState,
): SetDefaultModelOutcome {
    if (!modelType.isProvidedEligible) {
        return SetDefaultModelOutcome.InvalidAssignment(
            "Provided models can only be assigned to chat slots.",
        )
    }
    if (ProvidedModelCatalog.findByModelId(providedModelId) == null) {
        return SetDefaultModelOutcome.InvalidAssignment(
            "Provided model '$providedModelId' is not in the available catalog.",
        )
    }
    val enabledModelsState = enabledStateProvider()
    if (enabledModelsState.isSeeded && !enabledModelsState.isEnabled(providedModelId)) {
        return SetDefaultModelOutcome.InvalidAssignment(
            "Model '$providedModelId' is not enabled.",
        )
    }
    return SetDefaultModelOutcome.Success
}

internal fun ttsTargetOutcome(modelType: ModelType): SetDefaultModelOutcome =
    when (modelType) {
        ModelType.TTS -> SetDefaultModelOutcome.Success
        ModelType.LIVE_VOICE ->
            SetDefaultModelOutcome.InvalidAssignment("Live Voice slot is LIVE_VOICE-only.")
        ModelType.IMAGE_GENERATION ->
            SetDefaultModelOutcome.InvalidAssignment(
                "Image generation slot accepts a local model or a media provider.",
            )
        ModelType.IMAGE_EDIT ->
            SetDefaultModelOutcome.InvalidAssignment(
                "Image edit slot accepts a local model or a media provider.",
            )
        ModelType.VIDEO_GENERATION, ModelType.MUSIC_GENERATION ->
            SetDefaultModelOutcome.InvalidAssignment("Media generation slots are Media-only.")
        ModelType.VISION ->
            SetDefaultModelOutcome.InvalidAssignment("Vision slot requires an API model assignment.")
        else -> SetDefaultModelOutcome.Success
    }

internal fun mediaTargetOutcome(modelType: ModelType): SetDefaultModelOutcome =
    when (modelType) {
        ModelType.TTS -> SetDefaultModelOutcome.InvalidAssignment("TTS slot is TTS-only.")
        ModelType.LIVE_VOICE ->
            SetDefaultModelOutcome.InvalidAssignment("Live Voice slot is LIVE_VOICE-only.")
        ModelType.VIDEO_GENERATION, ModelType.MUSIC_GENERATION,
        ModelType.IMAGE_GENERATION, ModelType.IMAGE_EDIT,
            -> SetDefaultModelOutcome.Success
        ModelType.VISION ->
            SetDefaultModelOutcome.InvalidAssignment("Vision slot requires an API model assignment.")
        else -> SetDefaultModelOutcome.Success
    }

internal fun liveVoiceTargetOutcome(modelType: ModelType): SetDefaultModelOutcome =
    when (modelType) {
        ModelType.LIVE_VOICE -> SetDefaultModelOutcome.Success
        ModelType.TTS -> SetDefaultModelOutcome.InvalidAssignment("TTS slot is TTS-only.")
        ModelType.IMAGE_GENERATION ->
            SetDefaultModelOutcome.InvalidAssignment(
                "Image generation slot accepts a local model or a media provider.",
            )
        ModelType.IMAGE_EDIT ->
            SetDefaultModelOutcome.InvalidAssignment(
                "Image edit slot accepts a local model or a media provider.",
            )
        ModelType.VIDEO_GENERATION, ModelType.MUSIC_GENERATION ->
            SetDefaultModelOutcome.InvalidAssignment("Media generation slots are Media-only.")
        ModelType.VISION ->
            SetDefaultModelOutcome.InvalidAssignment("Vision slot requires an API model assignment.")
        else -> SetDefaultModelOutcome.Success
    }
