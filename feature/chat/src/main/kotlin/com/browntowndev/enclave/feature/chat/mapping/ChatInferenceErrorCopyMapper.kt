package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind

/**
 * Presentation copy and primary action for every typed chat inference failure.
 * Raw exception text, internal kinds, and HTTP status codes never enter this mapper.
 */
object ChatInferenceErrorCopyMapper {
    const val PROMPT_TOO_LARGE_TITLE = "Your prompt is too large for this model."
    const val MODEL_SETTINGS_DECRYPT_MESSAGE =
        "Could not read your model settings. Unlock your vault with your password and try again."

    data class Copy(
        val title: String,
        val body: String,
        val action: ChatTurnErrorAction? = null,
    )

    private const val MODEL_STOPPED_TITLE = "The response didn't finish"
    private const val MODEL_UNAVAILABLE_TITLE = "This model is unavailable"
    private const val PARTIAL_TEXT_NOTE = " Your partial text stays above."

    private val GENERIC_COPY =
        Copy(
            title = "Something went wrong",
            body = "Retry your message to try again.",
            action = ChatTurnErrorAction.RETRY,
        )

    private val UNKNOWN_COPY =
        Copy(
            title = "Something went wrong",
            body = "Retry your message. If it keeps happening, share the reference below.",
            action = ChatTurnErrorAction.RETRY,
        )

    private val PROVIDER_DOWN_COPY =
        Copy(
            title = MODEL_UNAVAILABLE_TITLE,
            body = "The provider couldn't respond right now. Pick another model to continue.",
            action = ChatTurnErrorAction.PICK_ANOTHER_MODEL,
        )

    private val NETWORK_COPY =
        Copy(
            title = "Couldn't reach the model",
            body = "Check your connection, then retry.",
            action = ChatTurnErrorAction.RETRY,
        )

    private val CREDENTIAL_COPY =
        Copy(
            title = "Can't access this provider's key",
            body = "Add or update this key in Settings to use cloud chat.",
            action = ChatTurnErrorAction.OPEN_SETTINGS,
        )

    private val COPY_BY_KIND: Map<ChatInferenceFailureKind, Copy> =
        mapOf(
            ChatInferenceFailureKind.GENERIC to GENERIC_COPY,
            ChatInferenceFailureKind.UNKNOWN to UNKNOWN_COPY,
            ChatInferenceFailureKind.AGENT_INTERNAL to GENERIC_COPY,
            ChatInferenceFailureKind.CREDENTIAL_VAULT_REQUIRED to CREDENTIAL_COPY,
            ChatInferenceFailureKind.AUTH_FAILURE to CREDENTIAL_COPY,
            ChatInferenceFailureKind.ACCESS_DENIED to CREDENTIAL_COPY,
            ChatInferenceFailureKind.ENDPOINT_NOT_FOUND to CREDENTIAL_COPY,
            ChatInferenceFailureKind.UNAUTHENTICATED to
                Copy(
                    title = "Sign in to continue",
                    body = "Check your account in Settings, then retry.",
                    action = ChatTurnErrorAction.OPEN_SETTINGS,
                ),
            ChatInferenceFailureKind.ENTITLEMENT_REQUIRED to
                Copy(
                    title = "This model isn't on your plan",
                    body = "Check your Enclave Cloud plan in Settings to continue.",
                    action = ChatTurnErrorAction.UPGRADE,
                ),
            ChatInferenceFailureKind.KEY_NOT_PROVISIONED to
                Copy(
                    title = "Setting up your cloud key",
                    body = "Your Enclave Cloud key isn't ready yet. Retry your message in a moment.",
                    action = ChatTurnErrorAction.RETRY,
                ),
            ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED to
                Copy(
                    title = "Monthly cloud limit reached",
                    body = "Upgrade your plan in Settings, or wait for your limit to reset.",
                    action = ChatTurnErrorAction.UPGRADE,
                ),
            ChatInferenceFailureKind.RATE_LIMITED to
                Copy(
                    title = "Rate limit reached",
                    body = "Wait a moment for your limit to reset, then retry.",
                    action = ChatTurnErrorAction.RETRY,
                ),
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE to PROVIDER_DOWN_COPY,
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED to PROVIDER_DOWN_COPY,
            ChatInferenceFailureKind.NETWORK_OFFLINE to NETWORK_COPY,
            ChatInferenceFailureKind.TRANSPORT_FAILURE to NETWORK_COPY,
            ChatInferenceFailureKind.INTERRUPTED to
                Copy(
                    title = MODEL_STOPPED_TITLE,
                    body = "Retry to send your message again.",
                    action = ChatTurnErrorAction.RETRY,
                ),
            ChatInferenceFailureKind.BUSY to
                Copy(
                    title = "Another message is running",
                    body = "Wait for it to finish, then retry.",
                    action = ChatTurnErrorAction.RETRY,
                ),
            ChatInferenceFailureKind.DECRYPT_FAILURE to
                Copy(
                    title = "Can't read your model settings",
                    body = "Unlock your vault with your password, then retry.",
                    action = ChatTurnErrorAction.RETRY,
                ),
            ChatInferenceFailureKind.PROMPT_TOO_LARGE to
                Copy(
                    title = PROMPT_TOO_LARGE_TITLE,
                    body = "Shorten your message or start a new chat, then retry.",
                ),
            ChatInferenceFailureKind.INVALID_REQUEST to
                Copy(
                    title = "The model rejected this request",
                    body = "Pick another model or shorten your conversation, then retry.",
                    action = ChatTurnErrorAction.PICK_ANOTHER_MODEL,
                ),
            ChatInferenceFailureKind.AGENT_LIMIT to
                Copy(
                    title = "This task hit the step limit",
                    body = "Split your request into smaller steps, then retry.",
                    action = ChatTurnErrorAction.RETRY,
                ),
            ChatInferenceFailureKind.TOKEN_LIMIT to
                Copy(
                    title = "This response hit the length limit",
                    body = "Shorten your prompt or start a new message, then retry.",
                ),
            ChatInferenceFailureKind.MODEL_STOPPED to
                Copy(
                    title = MODEL_STOPPED_TITLE,
                    body = "Retry to send your message again.",
                    action = ChatTurnErrorAction.RETRY,
                ),
            ChatInferenceFailureKind.TOOL_BLOCKED to
                Copy(
                    title = "That action was blocked",
                    body = "Retry or adjust your request.",
                    action = ChatTurnErrorAction.RETRY,
                ),
            ChatInferenceFailureKind.PROVIDED_MODEL_NOT_FOUND to
                Copy(
                    title = "This model isn't available",
                    body = "This Enclave Cloud model isn't available right now. Pick another model to continue.",
                    action = ChatTurnErrorAction.PICK_ANOTHER_MODEL,
                ),
            ChatInferenceFailureKind.BYOK_MODEL_NOT_FOUND to
                Copy(
                    title = "This model wasn't found",
                    body = "Your provider couldn't find this model. Pick another model or check its ID in Settings.",
                    action = ChatTurnErrorAction.PICK_ANOTHER_MODEL,
                ),
            ChatInferenceFailureKind.BYOK_KEY_UNREADABLE to
                Copy(
                    title = "Can't read your API key",
                    body = "Re-enter your provider key in Settings to continue.",
                    action = ChatTurnErrorAction.OPEN_SETTINGS,
                ),
            ChatInferenceFailureKind.BYOK_KEY_REJECTED to
                Copy(
                    title = "Your API key was rejected",
                    body = "Update your provider key in Settings, then retry.",
                    action = ChatTurnErrorAction.OPEN_SETTINGS,
                ),
            ChatInferenceFailureKind.PROVIDED_UPSTREAM_ERROR to
                Copy(
                    title = MODEL_UNAVAILABLE_TITLE,
                    body = "Enclave Cloud couldn't get a response right now. Pick another model or retry.",
                    action = ChatTurnErrorAction.PICK_ANOTHER_MODEL,
                ),
            ChatInferenceFailureKind.BYOK_UPSTREAM_ERROR to
                Copy(
                    title = MODEL_UNAVAILABLE_TITLE,
                    body = "Your provider couldn't respond right now. Pick another model or retry.",
                    action = ChatTurnErrorAction.PICK_ANOTHER_MODEL,
                ),
        )

    fun copyFor(
        kind: ChatInferenceFailureKind,
        isPartialStream: Boolean = false,
    ): Copy {
        val base = COPY_BY_KIND.getValue(kind)
        if (!isPartialStream) return base
        return when (kind) {
            ChatInferenceFailureKind.MODEL_STOPPED,
            ChatInferenceFailureKind.TRANSPORT_FAILURE,
            ChatInferenceFailureKind.NETWORK_OFFLINE,
            ->
                Copy(
                    title = MODEL_STOPPED_TITLE,
                    body = "Retry to send your message again.$PARTIAL_TEXT_NOTE",
                    action = ChatTurnErrorAction.RETRY,
                )
            else -> base.copy(body = base.body + PARTIAL_TEXT_NOTE)
        }
    }

    fun kindForCategory(category: ChatInferenceErrorCategory): ChatInferenceFailureKind =
        category.failureKind
}
