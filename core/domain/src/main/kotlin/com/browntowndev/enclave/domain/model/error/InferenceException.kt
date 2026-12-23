package com.browntowndev.enclave.domain.model.error

/**
 * Common supertype of every typed inference failure (ENC-1167): the
 * proxy-scoped [ProvidedInferenceException] hierarchy and the
 * speech-relay-scoped [SpeechRelayException] hierarchy both extend it,
 * so the relay session channel can carry either the shared
 * billing/session failures (reused verbatim from
 * [ProvidedInferenceException]) or the relay-only failures without
 * widening the proxy contract. Messages never carry tokens or secrets.
 */
sealed class InferenceException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
