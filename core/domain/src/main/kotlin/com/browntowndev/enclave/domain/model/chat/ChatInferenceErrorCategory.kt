package com.browntowndev.enclave.domain.model.chat

/**
 * Pure classification of a chat inference failure. Carries no user-facing copy;
 * presentation maps a category (with [ChatInferenceFailureKind]) to copy.
 */
enum class ChatInferenceErrorCategory {
    GENERIC,
    PROMPT_TOO_LARGE,
    BUSY,
    DECRYPT_FAILURE,
    RATE_LIMITED,
    AUTH_FAILURE,
    ACCESS_DENIED,
    ENDPOINT_NOT_FOUND,
    PROVIDER_UNAVAILABLE,
    TRANSPORT_FAILURE,
    INVALID_REQUEST,
    AGENT_LIMIT,
    TOKEN_LIMIT,
    AGENT_INTERNAL,
}
