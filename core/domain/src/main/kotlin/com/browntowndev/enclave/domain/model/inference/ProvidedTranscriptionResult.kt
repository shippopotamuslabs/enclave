package com.browntowndev.enclave.domain.model.inference

/**
 * Outcome of one provided cloud transcription request (ENC-1157).
 * `SignedOut` is an expected state (nobody signed in; dictation stays
 * on the local path), distinct from `Unauthenticated` (a token existed
 * but was rejected). No variant carries invented text: failures never
 * masquerade as an empty transcript. Audio and transcript contents
 * are never logged by the client.
 */
sealed interface ProvidedTranscriptionResult {
    data class Success(
        val text: String,
        val language: String? = null,
        val durationSeconds: Double? = null,
    ) : ProvidedTranscriptionResult

    data object SignedOut : ProvidedTranscriptionResult

    data object Unauthenticated : ProvidedTranscriptionResult

    data object RateLimited : ProvidedTranscriptionResult

    data class EntitlementRequired(val code: String) : ProvidedTranscriptionResult

    /** Allowance exhausted (fleet 402) — never charged upstream. */
    data object AllowanceExhausted : ProvidedTranscriptionResult

    /** Endpoint unconfigured, unreachable, upstream-errored, or unparsable. */
    data class Unavailable(val code: String) : ProvidedTranscriptionResult
}
