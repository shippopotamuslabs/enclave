package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.media.AspectRatio
import com.browntowndev.enclave.domain.model.media.GenerationQuality
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.MusicGenerationSettings
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.domain.model.media.VideoGenerationSettings

fun MediaCapability.toUi(): StudioMediaTypeUi =
    when (this) {
        MediaCapability.IMAGE -> StudioMediaTypeUi.IMAGE
        MediaCapability.VIDEO -> StudioMediaTypeUi.VIDEO
        MediaCapability.MUSIC -> StudioMediaTypeUi.MUSIC
    }

fun StudioMediaTypeUi.toDomain(): MediaCapability =
    when (this) {
        StudioMediaTypeUi.IMAGE -> MediaCapability.IMAGE
        StudioMediaTypeUi.VIDEO -> MediaCapability.VIDEO
        StudioMediaTypeUi.MUSIC -> MediaCapability.MUSIC
    }

fun AspectRatio.toUi(): StudioAspectRatioUi =
    runCatching { StudioAspectRatioUi.valueOf(name) }.getOrDefault(StudioAspectRatioUi.ONE_ONE)

fun StudioAspectRatioUi.toDomain(): AspectRatio =
    runCatching { AspectRatio.valueOf(name) }.getOrDefault(AspectRatio.ONE_ONE)

fun GenerationQuality.toUi(): StudioQualityUi =
    runCatching { StudioQualityUi.valueOf(name) }.getOrDefault(StudioQualityUi.SPEED)

fun StudioQualityUi.toDomain(): GenerationQuality =
    runCatching { GenerationQuality.valueOf(name) }.getOrDefault(GenerationQuality.SPEED)

fun GenerationSettings.toUi(): StudioGenerationSettingsUi =
    when (this) {
        is ImageGenerationSettings ->
            StudioImageSettingsUi(
                aspectRatio = aspectRatio.toUi(),
                quality = quality.toUi(),
                imageResolution = imageResolution,
                diffusionSteps = diffusionSteps,
                referenceImageUri = referenceImageUri,
                seed = seed,
                generationCount = generationCount,
                img2ImgDenoiseStrength = img2ImgDenoiseStrength,
            )
        is VideoGenerationSettings ->
            StudioVideoSettingsUi(
                aspectRatio = aspectRatio.toUi(),
                quality = quality.toUi(),
                videoDuration = videoDuration,
                apiDuration = apiDuration,
                videoResolution = videoResolution,
                autoGenerateVideo = autoGenerateVideo,
                referenceImageUri = referenceImageUri,
                seed = seed,
            )
        is MusicGenerationSettings ->
            StudioMusicSettingsUi(
                duration = duration,
                tempo = tempo,
            )
    }

fun StudioGenerationSettingsUi.toDomain(): GenerationSettings =
    when (this) {
        is StudioImageSettingsUi ->
            ImageGenerationSettings(
                aspectRatio = aspectRatio.toDomain(),
                quality = quality.toDomain(),
                imageResolution = imageResolution,
                diffusionSteps = diffusionSteps,
                referenceImageUri = referenceImageUri,
                seed = seed,
                generationCount = generationCount,
                img2ImgDenoiseStrength = img2ImgDenoiseStrength,
            )
        is StudioVideoSettingsUi ->
            VideoGenerationSettings(
                aspectRatio = aspectRatio.toDomain(),
                quality = quality.toDomain(),
                videoDuration = videoDuration,
                apiDuration = apiDuration,
                videoResolution = videoResolution,
                autoGenerateVideo = autoGenerateVideo,
                referenceImageUri = referenceImageUri,
                seed = seed,
            )
        is StudioMusicSettingsUi ->
            MusicGenerationSettings(
                duration = duration,
                tempo = tempo,
            )
    }

fun ProviderCapabilities.toUi(): StudioCapabilitiesUi =
    StudioCapabilitiesUi(
        supportedAspectRatios = supportedAspectRatios.map { it.toUi() },
        supportedImageQualities = supportedImageQualities.map { it.toUi() },
        supportedImageResolutions = supportedImageResolutions,
        supportedImageSteps = supportedImageSteps,
        defaultImageStep = defaultImageStep,
        supportedVideoQualities = supportedVideoQualities.map { it.toUi() },
        supportedVideoResolutions = supportedVideoResolutions,
        supportedVideoDurations = supportedVideoDurations,
        supportedVideoDurationTokens = supportedVideoDurationTokens,
        supportsVideo = supportsVideo,
        supportsMusic = supportsMusic,
        musicDurationStart = musicDurationRange.first,
        musicDurationEnd = musicDurationRange.last,
        musicTempoStart = musicTempoRange.first,
        musicTempoEnd = musicTempoRange.last,
    )
