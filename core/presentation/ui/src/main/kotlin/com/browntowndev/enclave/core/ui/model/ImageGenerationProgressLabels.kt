package com.browntowndev.enclave.core.ui.model

import com.browntowndev.enclave.domain.model.media.ImageGenerationProgress

/**
 * Display labels for [ImageGenerationProgress] (ENC-1046).
 *
 * The strings are presentation copy, so they live in the
 * presentation layer with the other UI models; `:core:domain` keeps
 * the progress events themselves and no user-facing text. The two
 * variants differ only by the trailing ellipsis, an intentional
 * difference pinned by characterization tests: the Studio surface
 * shows the plain label, the foreground-service notification shows
 * the ellipsized one.
 */

/** The one base label mapping; the two public variants differ only by the trailing ellipsis. */
private fun ImageGenerationProgress.baseLabel(): String =
    when (this) {
        ImageGenerationProgress.PreparingModel -> "Preparing model"
        ImageGenerationProgress.LoadingModel -> "Loading model"
        is ImageGenerationProgress.Generating -> "Generating image"
        ImageGenerationProgress.SavingOutput -> "Saving output"
    }

/** Label for the Studio presentation surface (no trailing ellipsis). */
fun ImageGenerationProgress.presentationLabel(): String = baseLabel()

/** Label for the foreground-service notification (trailing ellipsis). */
fun ImageGenerationProgress.notificationLabel(): String = baseLabel() + "..."
