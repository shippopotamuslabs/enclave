package com.browntowndev.enclave.domain.model.chat

/**
 * Typed classification of a chat inference failure emitted at the inference
 * seam. Presentation maps each kind directly to user copy and an action;
 * unrecognized failures collapse to [UNKNOWN] with a correlation reference.
 */
enum class ChatInferenceFailureKind {
    GENERIC,
    UNKNOWN,
    PROMPT_TOO_LARGE,
    BUSY,
    DECRYPT_FAILURE,
    CREDENTIAL_VAULT_REQUIRED,
    UNAUTHENTICATED,
    ENTITLEMENT_REQUIRED,
    KEY_NOT_PROVISIONED,
    RATE_LIMITED,
    AUTH_FAILURE,
    ACCESS_DENIED,
    ENDPOINT_NOT_FOUND,
    PROVIDER_UNAVAILABLE,
    PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
    NETWORK_OFFLINE,
    TRANSPORT_FAILURE,
    INVALID_REQUEST,
    AGENT_LIMIT,
    TOKEN_LIMIT,
    AGENT_INTERNAL,
    MODEL_STOPPED,
    ALLOWANCE_EXHAUSTED,
    TOOL_BLOCKED,
}
