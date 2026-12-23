package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.inference.StreamingSttEvent
import kotlinx.coroutines.flow.Flow

/**
 * Streams one dictation utterance to the speech relay (ENC-1166):
 * the caller feeds captured float samples (16 kHz mono, the capture
 * pipeline's rate — the relay's rate) and collects cumulative
 * [StreamingSttEvent.Partial]s while speaking plus one terminal
 * [StreamingSttEvent.Final] or [StreamingSttEvent.Failed]. Cancelling
 * collection cancels the relay session (cancel frame + disconnect);
 * completing [audio] ends the turn (finish frame) and the stream
 * completes after the terminal event. The implementation resolves
 * the Firebase ID token per session and threads the vault
 * credential id when a vaulted STT credential exists; callers never
 * see key material.
 */
fun interface StreamingSttPort {
    fun stream(audio: Flow<FloatArray>): Flow<StreamingSttEvent>
}
