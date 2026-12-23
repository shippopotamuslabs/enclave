package com.browntowndev.enclave.application.port.media

/**
 * True while the microphone is hot (prep, capture, or live partials)
 * — the tap-again-to-stop surface shared by dictation coordinators
 * and the input bar recording affordance (ENC-1166 review).
 */
val SpeechState.isActiveCaptureInput: Boolean
    get() =
        this is SpeechState.Listening ||
            this is SpeechState.Partial ||
            this is SpeechState.ModelLoading

/** True while microphone prep, capture, or transcription is in progress. */
val SpeechState.isActiveVoiceInput: Boolean
    get() =
        this is SpeechState.Listening ||
            this is SpeechState.Partial ||
            this is SpeechState.ModelLoading ||
            this is SpeechState.Transcribing
