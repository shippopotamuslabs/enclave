package com.browntowndev.enclave.domain.model.error

/**
 * Typed failures of the speech-relay TTS session (ENC-1167), scoped to
 * the relay wire/session contract. The shared billing/session failures
 * (`unauthenticated`, `entitlement_required`, `allowance_exhausted`,
 * `rate_limited`) stay in [ProvidedInferenceException] and are reused
 * by the relay mapping; only relay-only failures live here, so the
 * proxy contract keeps its frozen vocabulary.
 */
sealed class SpeechRelayException(
    message: String,
    cause: Throwable? = null,
) : InferenceException(message, cause) {
    /** Relay `4404 credential_not_found`: vault id unknown or provider-mismatched. */
    class CredentialNotFound :
        SpeechRelayException("The stored cloud credential was not found. Re-add it in Settings.")

    /** Relay client-side protocol failure (malformed frame, bad input, premature close, decode). */
    class ProtocolFailure(
        val reason: String,
        cause: Throwable? = null,
    ) : SpeechRelayException("Speech relay protocol error ($reason).", cause)

    /** Relay socket failure with no relay error frame; transient, retryable. */
    class NetworkUnavailable(cause: Throwable? = null) :
        SpeechRelayException("Speech relay connection failed.", cause)

    /** Voice slug the relay upstream does not serve; never sent to the relay. */
    class UnsupportedVoice(val voice: String) :
        SpeechRelayException("Unsupported cloud voice: $voice.")

    /** Relay `4400 unsupported_provider`: vault credential provider cannot serve TTS. */
    class UnsupportedProvider :
        SpeechRelayException(
            "This stored credential's provider does not support cloud TTS. " +
                "Choose a different provider in Settings.",
        )

    /** Relay `4403 provider-not-provided`: Provided branch refuses OpenAI/Google requests. */
    class ProviderNotProvided :
        SpeechRelayException(
            "This cloud voice requires a BYOK vault credential in Settings.",
        )

    /**
     * BYOK TTS credential is a device key, not a vault credential:
     * the relay accepts only vault credential ids, and silently falling
     * back to the metered Provided branch is forbidden (fail-closed).
     */
    class VaultCredentialRequired(cause: Throwable? = null) :
        SpeechRelayException(
            "Cloud TTS credentials must be stored in your BYOK vault. " +
                "Re-add the credential in Settings with vault storage.",
            cause,
        )
}
