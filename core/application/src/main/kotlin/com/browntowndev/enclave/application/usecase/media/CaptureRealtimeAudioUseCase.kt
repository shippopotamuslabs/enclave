package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.application.port.media.RealtimeAudioCapturePort
import com.browntowndev.enclave.application.port.media.RealtimeCaptureEvent
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/** Thin boundary over realtime microphone capture (ENC-651). */
open class CaptureRealtimeAudioUseCase
    @Inject
    constructor(
        private val realtimeAudioCapture: RealtimeAudioCapturePort,
    ) {
        open fun captureEvents(sampleRate: Int): Flow<RealtimeCaptureEvent> = realtimeAudioCapture.captureEvents(sampleRate)
    }
