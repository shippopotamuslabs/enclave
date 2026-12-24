package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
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
    catalogModelIds: Set<String>,
): SetDefaultModelOutcome {
    if (!modelType.isProvidedEligible) {
        return SetDefaultModelOutcome.InvalidAssignment(
            "Provided models can only be assigned to chat slots.",
        )
    }
    if (providedModelId !in catalogModelIds) {
        return SetDefaultModelOutcome.InvalidAssignment(
            "Provided model '$providedModelId' is not in the available catalog.",
        )
    }
    return SetDefaultModelOutcome.Success
}

/**
 * Allowlist rejection for a `PROVIDED` assignment against already-read
 * [enabledModelsState]. Seeded states use the allowlist check as
 * before. Unseeded states admit only ids in [defaultEnabledModelIds]
 * (the merged snapshot's default-enabled set, ENC-1043 R1), so a
 * live-only model the catalog grew after seeding cannot be assigned
 * sight-unseen behind the unseeded pass; the onboarding seed path
 * targets a default-enabled model and stays admitted.
 */
internal fun providedAllowlistRejection(
    enabledModelsState: EnabledModelsState,
    providedModelId: String,
    defaultEnabledModelIds: Set<String>,
): SetDefaultModelOutcome {
    val unseededOutsideDefaults =
        !enabledModelsState.isSeeded && providedModelId !in defaultEnabledModelIds
    return if (unseededOutsideDefaults || !enabledModelsState.admitsAssignment(providedModelId)) {
        SetDefaultModelOutcome.InvalidAssignment(
            "Model '$providedModelId' is not enabled.",
        )
    } else {
        SetDefaultModelOutcome.Success
    }
}

/**
 * Allowlist rejection for an OpenRouter BYOK assignment (ENC-1045): unseeded
 * admits every config id; seeded admits only enabled ids. Mirrors
 * [providedAllowlistRejection] for the separate BYOK set.
 */
internal fun byokAllowlistRejection(
    byokEnabledModelsState: ByokEnabledModelsState,
    configId: String,
): SetDefaultModelOutcome =
    if (!byokEnabledModelsState.admitsAssignment(configId)) {
        SetDefaultModelOutcome.InvalidAssignment(
            "Model '$configId' is not enabled.",
        )
    } else {
        SetDefaultModelOutcome.Success
    }

/**
 * Allowlist rejection for a local assignment (ENC-1045): unseeded admits
 * every config id; seeded admits only enabled ids.
 */
internal fun localAllowlistRejection(
    localEnabledModelsState: LocalEnabledModelsState,
    configId: String,
): SetDefaultModelOutcome =
    if (!localEnabledModelsState.admitsAssignment(configId)) {
        SetDefaultModelOutcome.InvalidAssignment(
            "Model '$configId' is not enabled.",
        )
    } else {
        SetDefaultModelOutcome.Success
    }

internal fun ttsTargetOutcome(modelType: ModelType): SetDefaultModelOutcome =
    when (modelType) {
        // ENC-654: deprecated slots accept no new assignments of any target kind.
        ModelType.FAST, ModelType.THINKING ->
            SetDefaultModelOutcome.InvalidAssignment(
                "Fast and Thinking slots are deprecated; assign to the Default slot.",
            )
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
        ModelType.FAST, ModelType.THINKING ->
            SetDefaultModelOutcome.InvalidAssignment(
                "Fast and Thinking slots are deprecated; assign to the Default slot.",
            )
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
        ModelType.FAST, ModelType.THINKING ->
            SetDefaultModelOutcome.InvalidAssignment(
                "Fast and Thinking slots are deprecated; assign to the Default slot.",
            )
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
