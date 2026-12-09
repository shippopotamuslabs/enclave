package com.browntowndev.enclave.application.usecase.studio

import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.domain.model.media.ImageGenerationProgress
import javax.inject.Inject

/**
 * Generation-progress reporting entry points (ENC-523/ENC-264):
 * services publish generation state through use cases, never ports.
 */
class ReportStudioGenerationProgressUseCase
    @Inject
    constructor(
        private val studioRepository: StudioPort,
    ) {
        operator fun invoke(progress: ImageGenerationProgress) {
            studioRepository.reportGenerationProgress(progress)
        }
    }

class ReportStudioGenerationErrorUseCase
    @Inject
    constructor(
        private val studioRepository: StudioPort,
    ) {
        suspend operator fun invoke(message: String) {
            studioRepository.reportGenerationError(message)
        }
    }

class ClearOwnedStudioGenerationUseCase
    @Inject
    constructor(
        private val studioRepository: StudioPort,
    ) {
        operator fun invoke(generationId: String) {
            studioRepository.clearGenerationProgressIfOwned(generationId)
            studioRepository.clearActiveGenerationIfOwned(generationId)
        }
    }
