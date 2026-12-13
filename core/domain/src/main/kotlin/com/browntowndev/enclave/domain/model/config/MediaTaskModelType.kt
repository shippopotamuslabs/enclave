package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ModelType

fun MediaTask.toModelType(): ModelType =
    when (this) {
        MediaTask.TEXT_TO_IMAGE -> ModelType.IMAGE_GENERATION
        MediaTask.EDIT_IMAGE -> ModelType.IMAGE_EDIT
        MediaTask.TEXT_TO_VIDEO -> ModelType.VIDEO_GENERATION
        MediaTask.IMAGE_TO_VIDEO -> ModelType.IMAGE_TO_VIDEO
    }

fun ModelType.toMediaTaskOrNull(): MediaTask? =
    when (this) {
        ModelType.IMAGE_GENERATION -> MediaTask.TEXT_TO_IMAGE
        ModelType.IMAGE_EDIT -> MediaTask.EDIT_IMAGE
        ModelType.VIDEO_GENERATION -> MediaTask.TEXT_TO_VIDEO
        ModelType.IMAGE_TO_VIDEO -> MediaTask.IMAGE_TO_VIDEO
        else -> null
    }

fun MediaCapability.toModelType(): ModelType =
    when (this) {
        MediaCapability.IMAGE -> ModelType.IMAGE_GENERATION
        MediaCapability.VIDEO -> ModelType.VIDEO_GENERATION
        MediaCapability.MUSIC -> ModelType.MUSIC_GENERATION
    }

/**
 * Model slots a media asset serves: one per selected task, falling back to
 * the capability's legacy slot when no task is selected (e.g. MUSIC, which
 * has no MediaTask). Shared by Settings and onboarding so default
 * assignment and completion reporting derive slots identically.
 */
fun mediaModelTypesFor(
    capability: MediaCapability,
    tasks: Set<MediaTask>,
): Set<ModelType> =
    if (tasks.isNotEmpty()) {
        tasks.map { it.toModelType() }.toSet()
    } else {
        setOf(capability.toModelType())
    }
