package com.browntowndev.enclave.domain.model.chat

/**
 * Pure classification of a chat inference failure. Carries no user-facing copy;
 * presentation maps a category (with [ChatInferenceFailureKind]) to copy. Each
 * entry's [failureKind] is its default kind, for snapshots recorded before
 * kinds existed.
 */
enum class ChatInferenceErrorCategory(
    val failureKind: ChatInferenceFailureKind,
) {
    GENERIC(ChatInferenceFailureKind.GENERIC),
    PROMPT_TOO_LARGE(ChatInferenceFailureKind.PROMPT_TOO_LARGE),
    BUSY(ChatInferenceFailureKind.BUSY),
    DECRYPT_FAILURE(ChatInferenceFailureKind.DECRYPT_FAILURE),
    RATE_LIMITED(ChatInferenceFailureKind.RATE_LIMITED),
    AUTH_FAILURE(ChatInferenceFailureKind.AUTH_FAILURE),
    ACCESS_DENIED(ChatInferenceFailureKind.ACCESS_DENIED),
    ENDPOINT_NOT_FOUND(ChatInferenceFailureKind.ENDPOINT_NOT_FOUND),
    PROVIDER_UNAVAILABLE(ChatInferenceFailureKind.PROVIDER_UNAVAILABLE),
    TRANSPORT_FAILURE(ChatInferenceFailureKind.TRANSPORT_FAILURE),
    INVALID_REQUEST(ChatInferenceFailureKind.INVALID_REQUEST),
    AGENT_LIMIT(ChatInferenceFailureKind.AGENT_LIMIT),
    TOKEN_LIMIT(ChatInferenceFailureKind.TOKEN_LIMIT),
    AGENT_INTERNAL(ChatInferenceFailureKind.AGENT_INTERNAL),
}
