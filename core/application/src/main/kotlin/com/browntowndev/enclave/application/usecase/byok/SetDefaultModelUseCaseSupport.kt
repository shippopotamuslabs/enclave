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
/**
 * Synchronous pure rejection check for a `PROVIDED` assignment: slot
 * eligibility and catalog membership only. Runs before the allowlist lock so
 * statically invalid assignments never touch allowlist storage. The allowlist
 * check ([providedAllowlistRejection]) stays inside the lock.
 */
internal fun providedStaticRejection(
    modelType: ModelType,
    providedModelId: String,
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
    return SetDefaultModelOutcome.Success
}

/** Allowlist rejection for a `PROVIDED` assignment against already-read [enabledModelsState]. */
internal fun providedAllowlistRejection(
    enabledModelsState: EnabledModelsState,
    providedModelId: String,
): SetDefaultModelOutcome =
    if (enabledModelsState.isSeeded && !enabledModelsState.isEnabled(providedModelId)) {
        SetDefaultModelOutcome.InvalidAssignment(
            "Model '$providedModelId' is not enabled.",
        )
    } else {
        SetDefaultModelOutcome.Success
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
