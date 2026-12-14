package com.browntowndev.enclave.feature.studio.test

import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import com.browntowndev.enclave.domain.model.media.StudioModelOverride
import com.browntowndev.enclave.application.port.media.StudioGenerationDispatcherPort

data class StartedArgs(
    val prompt: String,
    val mediaType: MediaCapability,
    val settings: GenerationSettings,
    val generationId: String,
    val override: StudioModelOverride?,
)

class FakeStudioGenerationDispatcher : StudioGenerationDispatcherPort {
    val startedCalls = mutableListOf<StartedArgs>()

    /** When set, [startGeneration] records the call then throws this instead of returning. */
    var startFailure: Throwable? = null

    var stopCount = 0
        private set

    val lastStarted: StartedArgs?
        get() = startedCalls.lastOrNull()

    override fun startGeneration(
        prompt: String,
        mediaType: MediaCapability,
        settings: GenerationSettings,
        generationId: String,
        override: StudioModelOverride?,
    ) {
        startFailure?.let { throw it }
        startedCalls +=
            StartedArgs(
                prompt = prompt,
                mediaType = mediaType,
                settings = settings,
                generationId = generationId,
                override = override,
            )
    }

    override fun stopGeneration() {
        stopCount++
    }
}
