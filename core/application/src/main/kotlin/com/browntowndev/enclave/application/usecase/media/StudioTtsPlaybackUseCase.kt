package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.application.port.media.TtsPlaybackControllerPort
import com.browntowndev.enclave.application.port.media.TtsPlaybackStatus
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/**
 * Application entry point for studio TTS preview playback (ENC-228):
 * delegates to the playback controller port so presentation
 * coordinators never inject the port directly.
 */
class StudioTtsPlaybackUseCase
    @Inject
    constructor(
        private val playbackController: TtsPlaybackControllerPort,
    ) {
        operator fun invoke(text: String): Flow<TtsPlaybackStatus> = playbackController.play(text)

        fun stop() {
            playbackController.stop()
        }
    }
