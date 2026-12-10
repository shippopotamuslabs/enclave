package com.browntowndev.enclave.core.infrastructure.inference.media.local

import com.browntowndev.enclave.application.port.media.LocalImageGenerationCancelPort
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalImageGenerationCancelPortImpl
    @Inject
    constructor(
        private val engine: LocalImageGenerationEngine,
    ) : LocalImageGenerationCancelPort {
        override fun cancelActiveGeneration() {
            engine.cancel()
        }
    }
