package com.browntowndev.enclave.domain.model.settings

/**
 * Where one-shot dictation transcription runs (ENC-1157). [LOCAL] is the
 * on-device Whisper path and remains the default (raw); [CLOUD] uploads
 * the buffered utterance to the provided transcription endpoint, with
 * visible fallback to [LOCAL] on any cloud failure.
 */
enum class TranscriptionMode {
    LOCAL,
    CLOUD,
}

/**
 * Post-transcription text treatment for dictation (ENC-1157). [RAW]
 * inserts the transcript exactly as recognized and is the default;
 * [POLISHED] applies the deterministic cleanup at the dictation seam,
 * honored only in prompt mode. Raw text is always retained so cleanup
 * can be undone in one tap.
 */
enum class DictationStyle {
    RAW,
    POLISHED,
}
