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
    /** The turn was cut short by interruption (process or stream loss), slice G chomp. */
    INTERRUPTED,
    INVALID_REQUEST,
    AGENT_LIMIT,
    TOKEN_LIMIT,
    AGENT_INTERNAL,
    MODEL_STOPPED,
    ALLOWANCE_EXHAUSTED,
    TOOL_BLOCKED,
    PROVIDED_MODEL_NOT_FOUND,
    BYOK_MODEL_NOT_FOUND,
    BYOK_KEY_UNREADABLE,
    BYOK_KEY_REJECTED,
    PROVIDED_UPSTREAM_ERROR,
    BYOK_UPSTREAM_ERROR,
}
