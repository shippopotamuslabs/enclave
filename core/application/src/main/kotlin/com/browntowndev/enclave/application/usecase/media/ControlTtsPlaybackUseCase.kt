package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.application.port.media.TtsPlaybackControllerPort
import com.browntowndev.enclave.application.port.media.TtsPlaybackStatus
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/** Thin boundary over TTS playback control (ENC-651). */
open class ControlTtsPlaybackUseCase
    @Inject
    constructor(
        private val playbackController: TtsPlaybackControllerPort,
    ) {
        open fun play(text: String): Flow<TtsPlaybackStatus> = playbackController.play(text)

        open fun stop() = playbackController.stop()

        open fun pause() = playbackController.pause()

        open fun resume() = playbackController.resume()
    }
