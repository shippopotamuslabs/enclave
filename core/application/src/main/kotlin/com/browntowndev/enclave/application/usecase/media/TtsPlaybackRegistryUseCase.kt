package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.application.port.media.TtsPlaybackRegistryPort
import com.browntowndev.enclave.application.port.media.TtsPlaybackRequest
import com.browntowndev.enclave.application.port.media.TtsPlaybackStatus
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/** Thin boundary over the in-memory TTS playback registry (ENC-651). */
open class TtsPlaybackRegistryUseCase
    @Inject
    constructor(
        private val registry: TtsPlaybackRegistryPort,
    ) {
        open fun register(request: TtsPlaybackRequest): String = registry.register(request)

        open fun observeStatus(requestId: String): Flow<TtsPlaybackStatus>? = registry.observeStatus(requestId)

        open fun publishStatus(
            requestId: String,
            status: TtsPlaybackStatus,
        ): Boolean = registry.publishStatus(requestId, status)

        open fun remove(requestId: String): Boolean = registry.remove(requestId)
    }
