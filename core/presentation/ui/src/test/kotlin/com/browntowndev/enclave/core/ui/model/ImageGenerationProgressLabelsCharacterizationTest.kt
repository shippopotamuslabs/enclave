package com.browntowndev.enclave.core.ui.model

import com.browntowndev.enclave.domain.model.media.ImageGenerationProgress
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * ENC-792 characterization, moved with the labels to the presentation
 * layer in ENC-1046: pin both pre-dedup label variants exactly.
 *
 * Before this extraction, `MultimediaGenerationService.notificationLabel()`
 * used trailing ellipses and `StudioGenerationCoordinator.toPresentationLabel()`
 * did not. Both ignored the Generating step/total. The label functions
 * must keep both spellings byte-for-byte.
 */
@Tag("characterization")
class ImageGenerationProgressLabelsCharacterizationTest {
    @Test
    fun notificationLabel_pinsEllipsizedVariants() {
        assertEquals("Preparing model...", ImageGenerationProgress.PreparingModel.notificationLabel())
        assertEquals("Loading model...", ImageGenerationProgress.LoadingModel.notificationLabel())
        assertEquals("Generating image...", ImageGenerationProgress.Generating(step = 3, totalSteps = 20).notificationLabel())
        assertEquals("Saving output...", ImageGenerationProgress.SavingOutput.notificationLabel())
    }

    @Test
    fun presentationLabel_pinsPlainVariants() {
        assertEquals("Preparing model", ImageGenerationProgress.PreparingModel.presentationLabel())
        assertEquals("Loading model", ImageGenerationProgress.LoadingModel.presentationLabel())
        assertEquals("Generating image", ImageGenerationProgress.Generating(step = 3, totalSteps = 20).presentationLabel())
        assertEquals("Saving output", ImageGenerationProgress.SavingOutput.presentationLabel())
    }

    @Test
    fun generatingLabel_ignoresStepAndTotal() {
        assertEquals(
            ImageGenerationProgress.Generating(step = 0, totalSteps = 0).notificationLabel(),
            ImageGenerationProgress.Generating(step = 99, totalSteps = 100).notificationLabel(),
        )
        assertEquals(
            ImageGenerationProgress.Generating(step = 0, totalSteps = 0).presentationLabel(),
            ImageGenerationProgress.Generating(step = 99, totalSteps = 100).presentationLabel(),
        )
    }
}
