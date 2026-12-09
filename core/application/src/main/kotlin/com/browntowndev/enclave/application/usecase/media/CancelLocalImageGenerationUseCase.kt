package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.application.port.media.LocalImageGenerationCancelPort
import javax.inject.Inject

/**Cancels an in-flight local image generation (ENC-523). */
class CancelLocalImageGenerationUseCase
    @Inject
    constructor(
        private val cancelPort: LocalImageGenerationCancelPort,
    ) {
        operator fun invoke() {
            cancelPort.cancelActiveGeneration()
        }
    }
