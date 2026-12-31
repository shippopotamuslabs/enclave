package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ModelType

/** Mirror of domain model source (ENC-651); PROVIDED added by ENC-1148 so the round trip stays total/injective. */
@Immutable
enum class ModelSourceUi {
    ON_DEVICE,
    API,
    PROVIDED,
}

@Immutable
enum class ModelTypeUi(
    val displayLabel: String,
) {
    MAIN("Synthesis"),
    DEFAULT("Default"),
    VISION("Vision (API)"),
    TTS("Text-to-Speech"),
    LIVE_VOICE("Live Voice"),
    IMAGE_GENERATION("Image Generation"),
    IMAGE_EDIT("Image Edit"),
    VIDEO_GENERATION("Video Generation"),
    IMAGE_TO_VIDEO("Image to Video"),
    MUSIC_GENERATION("Music Generation"),
    DRAFT_ONE("Draft 1"),
    DRAFT_TWO("Draft 2"),
    FINAL_SYNTHESIS("Final Refinement"),
    UNASSIGNED("Unassigned"),
}

internal val MODEL_TYPE_UI_BY_DOMAIN: Map<ModelType, ModelTypeUi> =
    mapOf(
        ModelType.MAIN to ModelTypeUi.MAIN,
        ModelType.DEFAULT to ModelTypeUi.DEFAULT,
        ModelType.VISION to ModelTypeUi.VISION,
        ModelType.TTS to ModelTypeUi.TTS,
        ModelType.LIVE_VOICE to ModelTypeUi.LIVE_VOICE,
        ModelType.IMAGE_GENERATION to ModelTypeUi.IMAGE_GENERATION,
        ModelType.IMAGE_EDIT to ModelTypeUi.IMAGE_EDIT,
        ModelType.VIDEO_GENERATION to ModelTypeUi.VIDEO_GENERATION,
        ModelType.IMAGE_TO_VIDEO to ModelTypeUi.IMAGE_TO_VIDEO,
        ModelType.MUSIC_GENERATION to ModelTypeUi.MUSIC_GENERATION,
        ModelType.DRAFT_ONE to ModelTypeUi.DRAFT_ONE,
        ModelType.DRAFT_TWO to ModelTypeUi.DRAFT_TWO,
        ModelType.FINAL_SYNTHESIS to ModelTypeUi.FINAL_SYNTHESIS,
        ModelType.UNASSIGNED to ModelTypeUi.UNASSIGNED,
    )

private val MODEL_TYPE_BY_UI: Map<ModelTypeUi, ModelType> =
    MODEL_TYPE_UI_BY_DOMAIN.entries
        .associate { (domain, ui) -> ui to domain }

@Immutable
data class ConfiguredModelUi(
    val id: String,
    val displayName: String,
    val modelId: String,
    val isMultimodal: Boolean,
)

internal fun com.browntowndev.enclave.domain.model.inference.ModelSource.toUi(): ModelSourceUi =
    when (this) {
        com.browntowndev.enclave.domain.model.inference.ModelSource.ON_DEVICE -> ModelSourceUi.ON_DEVICE
        com.browntowndev.enclave.domain.model.inference.ModelSource.API -> ModelSourceUi.API
        com.browntowndev.enclave.domain.model.inference.ModelSource.PROVIDED -> ModelSourceUi.PROVIDED
    }

internal fun ModelSourceUi.toDomain(): com.browntowndev.enclave.domain.model.inference.ModelSource =
    when (this) {
        ModelSourceUi.ON_DEVICE -> com.browntowndev.enclave.domain.model.inference.ModelSource.ON_DEVICE
        ModelSourceUi.API -> com.browntowndev.enclave.domain.model.inference.ModelSource.API
        ModelSourceUi.PROVIDED -> com.browntowndev.enclave.domain.model.inference.ModelSource.PROVIDED
    }

internal fun ModelType.toUi(): ModelTypeUi = MODEL_TYPE_UI_BY_DOMAIN.getValue(this)

internal fun ModelTypeUi.toDomain(): ModelType = MODEL_TYPE_BY_UI.getValue(this)

internal fun ApiModelConfiguration.toUi(): ConfiguredModelUi =
    ConfiguredModelUi(
        id = id.value,
        displayName = displayName,
        modelId = modelId,
        isMultimodal = isMultimodal,
    )
