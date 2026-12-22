package com.browntowndev.enclave.application.port.media

sealed class SpeechState {
    data object Idle : SpeechState()

    data object ModelLoading : SpeechState()

    data class Listening(
        val volume: Float,
        // Supplied by the producer from its injected Clock (ENC-776):
        // application code must not read the system clock directly.
        val tick: Long,
    ) : SpeechState()

    data object Transcribing : SpeechState()

    data class FinalText(
        val text: String,
        // Transcript exactly as recognized (ENC-1157); [text] may carry a
        // prompt-mode-only cleanup, so undo restores this raw value.
        val rawText: String = text,
        // True when cloud transcription failed/unavailable and the same
        // buffered utterance was transcribed by local Whisper instead.
        val usedLocalFallback: Boolean = false,
    ) : SpeechState()

    data class Error(
        val message: String,
    ) : SpeechState()
}
