package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.application.port.media.StreamingAudioConfig
import com.browntowndev.enclave.application.port.media.StreamingAudioPlayerPort
import javax.inject.Inject

/** Thin boundary over streaming audio playback (ENC-651). */
open class StreamingAudioPlaybackUseCase
    @Inject
    constructor(
        private val streamingAudioPlayer: StreamingAudioPlayerPort,
    ) {
        open suspend fun initialize(config: StreamingAudioConfig) = streamingAudioPlayer.initialize(config)

        open suspend fun enqueueChunk(audioChunk: ByteArray) = streamingAudioPlayer.enqueueChunk(audioChunk)

        open fun startPlayback() = streamingAudioPlayer.startPlayback()

        open fun stop() = streamingAudioPlayer.stop()

        open fun isInitialized(): Boolean = streamingAudioPlayer.isInitialized()
    }
