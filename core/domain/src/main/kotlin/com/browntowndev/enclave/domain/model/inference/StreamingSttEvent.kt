package com.browntowndev.enclave.domain.model.inference

/**
 * One event from a streaming speech-to-text dictation session
 * (ENC-1166): the relay session behind
 * `StreamingSttPort` emits these while the caller streams microphone
 * PCM16 samples in. [Partial] texts are cumulative (each replaces the
 * previous display text, never appended); [Final] is the completed
 * transcript and the terminal success event. [Failed] carries a
 * typed [StreamingSttFailure] and is terminal: partials are never
 * promoted to a final. Transcript contents are never logged by
 * clients.
 */
sealed interface StreamingSttEvent {
    /** The relay upstream accepted the session. */
    data object Ready : StreamingSttEvent

    /** Cumulative interim transcript while speaking. */
    data class Partial(
        val text: String,
    ) : StreamingSttEvent

    /** Completed transcript; the session is done. */
    data class Final(
        val text: String,
    ) : StreamingSttEvent

    /** Terminal failure before a final transcript. */
    data class Failed(
        val failure: StreamingSttFailure,
    ) : StreamingSttEvent
}

/**
 * Typed terminal failure of a streaming STT session (ENC-1166).
 * Relay wire reasons (`relay/src/protocol.ts`) map to the first
 * group exactly once in the client's protocol parser; unrecognized
 * wire reasons collapse to [UNAVAILABLE]. Client-minted values cover
 * the no-socket paths: [SIGNED_OUT] (no Firebase token),
 * [NETWORK_ERROR] (socket failure/close before a final),
 * [CREDENTIAL_RESOLUTION_FAILED] (vault lookup threw — fail closed,
 * never silently metered), [TIMEOUT] (session did not settle within
 * the client's post-finish deadline), and [UNAVAILABLE] (any other
 * client-side failure, e.g. the audio producer throwing).
 */
enum class StreamingSttFailure {
    SIGNED_OUT,
    UNAUTHENTICATED,
    ENTITLEMENT_REQUIRED,
    RATE_LIMITED,
    PROVIDER_RATE_LIMITED,
    ALLOWANCE_EXHAUSTED,
    CREDENTIAL_NOT_FOUND,
    CLOUD_UNCONFIGURED,
    PROTOCOL,
    PROTOCOL_TIMEOUT,
    PROVIDER_UNAVAILABLE,
    PROVIDER_INVALID,
    EMPTY_TRANSCRIPT,
    INTERNAL,
    NETWORK_ERROR,
    UNAVAILABLE,
    CREDENTIAL_RESOLUTION_FAILED,
    TIMEOUT,
}
