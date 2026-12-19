package com.browntowndev.enclave.domain.model.media

/**
 * Progress events emitted by the on-device image-generation pipeline.
 *
 * The transport stays out of Room and off the main thread; remote providers do not emit these.
 */
sealed interface ImageGenerationProgress {
    data object PreparingModel : ImageGenerationProgress

    data object LoadingModel : ImageGenerationProgress

    data class Generating(
        val step: Int,
        val totalSteps: Int,
    ) : ImageGenerationProgress

    data object SavingOutput : ImageGenerationProgress
}

/**
 * Shared label for the Studio presentation surface (no trailing ellipsis).
 * Single source for the strings previously duplicated in
 * `StudioGenerationCoordinator` (ENC-792).
 */
fun ImageGenerationProgress.presentationLabel(): String =
    when (this) {
        ImageGenerationProgress.PreparingModel -> "Preparing model"
        ImageGenerationProgress.LoadingModel -> "Loading model"
        is ImageGenerationProgress.Generating -> "Generating image"
        ImageGenerationProgress.SavingOutput -> "Saving output"
    }

/**
 * Shared label for the foreground-service notification (trailing ellipsis).
 * Single source for the strings previously duplicated in
 * `MultimediaGenerationService` (ENC-792). The ellipsis difference from
 * [presentationLabel] is intentional and pinned by characterization tests.
 */
fun ImageGenerationProgress.notificationLabel(): String =
    when (this) {
        ImageGenerationProgress.PreparingModel -> "Preparing model..."
        ImageGenerationProgress.LoadingModel -> "Loading model..."
        is ImageGenerationProgress.Generating -> "Generating image..."
        ImageGenerationProgress.SavingOutput -> "Saving output..."
    }
