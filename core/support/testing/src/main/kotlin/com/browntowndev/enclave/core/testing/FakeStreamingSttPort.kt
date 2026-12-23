package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.StreamingSttPort
import com.browntowndev.enclave.domain.model.inference.StreamingSttEvent
import com.browntowndev.enclave.domain.model.inference.StreamingSttFailure
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Fake for the streaming relay STT port (ENC-1166): drains the audio
 * flow (counting samples), then emits the seeded [events]. Seed a
 * [StreamingSttEvent.Failed] to exercise callers' local fallback.
 */
class FakeStreamingSttPort(
    var events: List<StreamingSttEvent> = listOf(StreamingSttEvent.Failed(StreamingSttFailure.SIGNED_OUT)),
) : StreamingSttPort {
    var streamCalls = 0
        private set

    var receivedSamples = 0
        private set

    override fun stream(audio: Flow<FloatArray>): Flow<StreamingSttEvent> =
        flow {
            streamCalls++
            audio.collect { receivedSamples += it.size }
            events.forEach { emit(it) }
        }
}
