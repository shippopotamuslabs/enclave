package com.browntowndev.enclave.feature.studio.coordinators

import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.MusicGenerationSettings
import com.browntowndev.enclave.domain.model.media.VideoGenerationSettings

/** Default generation settings for a media type, preserving any reference image. */
internal fun defaultSettingsFor(
    type: MediaCapability,
    referenceImageUri: String?,
): GenerationSettings =
    when (type) {
        MediaCapability.IMAGE -> ImageGenerationSettings(referenceImageUri = referenceImageUri)
        MediaCapability.VIDEO -> VideoGenerationSettings(referenceImageUri = referenceImageUri)
        MediaCapability.MUSIC -> MusicGenerationSettings()
    }
