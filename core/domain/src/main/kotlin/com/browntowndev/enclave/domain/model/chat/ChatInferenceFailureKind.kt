package com.browntowndev.enclave.domain.model.chat

/**
 * Branch-level classification of a chat inference failure: which failure path
 * produced the error. Finer-grained than [ChatInferenceErrorCategory] because a
 * category's default copy depends on the branch that produced it (for example
 * retry-exhausted provider failures versus a merely unavailable provider).
 * Pure kind identifiers only; presentation owns the copy for each kind.
 */
enum class ChatInferenceFailureKind {
    GENERIC,
    PROMPT_TOO_LARGE,
    BUSY,
    DECRYPT_FAILURE,
    RATE_LIMITED,
    AUTH_FAILURE,
    ACCESS_DENIED,
    ENDPOINT_NOT_FOUND,
    PROVIDER_UNAVAILABLE,
    PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
    TRANSPORT_FAILURE,
    INVALID_REQUEST,
    AGENT_LIMIT,
    TOKEN_LIMIT,
    AGENT_INTERNAL,
    MODEL_STOPPED,
    ALLOWANCE_EXHAUSTED,
}
