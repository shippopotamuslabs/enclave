package com.browntowndev.enclave.domain.model.error

/**
 * Typed failures of the speech-relay TTS session, scoped to the relay
 * wire/session contract. Shared billing/session failures reuse
 * [ProvidedInferenceException].
 */
sealed class SpeechRelayException(
    message: String,
    cause: Throwable? = null,
) : InferenceException(message, cause) {
    /** Relay `4404 credential_not_found`: vault id unknown or provider-mismatched. */
    class CredentialNotFound :
        SpeechRelayException("We couldn't find the stored cloud credential. Re-add it in Settings.")

    /** Relay client-side protocol failure (malformed frame, bad input, premature close, decode). */
    class ProtocolFailure(
        val reason: String,
        cause: Throwable? = null,
    ) : SpeechRelayException("Speech relay protocol error ($reason).", cause)

    /** Relay socket failure with no relay error frame; transient, retryable. */
    class NetworkUnavailable(cause: Throwable? = null) :
        SpeechRelayException("Speech relay connection failed.", cause)

    /** Relay `4400 unsupported_provider`: vault credential provider cannot serve TTS. */
    class UnsupportedProvider :
        SpeechRelayException(
            "This credential's provider doesn't support cloud TTS. Pick a different provider in Settings.",
        )

    /** Relay `4403 provider-not-provided`: Provided branch refuses OpenAI/Google requests. */
    class ProviderNotProvided :
        SpeechRelayException(
            "This cloud voice needs a BYOK vault credential. Add one in Settings to continue.",
        )

    /**
     * BYOK TTS credential is a device key, not a vault credential: the
     * relay accepts only vault credential ids and never falls back to
     * the metered Provided branch.
     */
    class VaultCredentialRequired(cause: Throwable? = null) :
        SpeechRelayException(
            "Store this cloud TTS key in your BYOK vault. Re-add it in Settings with vault storage.",
            cause,
        )
}
