package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.feature.chat.ChatNoticeAction

/**
 * Presentation copy for typed chat inference failures (ENC-275).
 *
 * Every string is relocated verbatim from the former domain
 * `ChatInferenceUserErrorMapper` / `ChatInferenceUserError`: classification
 * (kind + sanitized provider detail) arrives from the application layer, and
 * this mapper owns how each kind reads to the user. When a sanitized provider
 * detail is present it becomes the title, exactly as the former
 * provider-first mapping behaved.
 */
object ChatInferenceErrorCopyMapper {
    const val PROMPT_TOO_LARGE_TITLE = "Your prompt is too large for this model."
    const val MODEL_SETTINGS_DECRYPT_MESSAGE =
        "Could not read your model settings. Unlock your vault with your password and try again."

    private const val GENERIC_TITLE = "Something went wrong."
    private const val GENERIC_HINT =
        "Please try again. If you use a cloud provider, check your API key and settings."
    private const val BUSY_TITLE = "Another message is in progress. Please wait until it completes."
    private const val RATE_LIMIT_HINT =
        "If you are on a subscription plan, your usage limits may have been exceeded, " +
            "or the provider is rejecting too many requests. Wait for your limit to reset or check your account."
    private const val RETRY_EXHAUSTED_FALLBACK_TITLE = "The model provider failed after several retry attempts."
    private const val RETRY_EXHAUSTED_FALLBACK_HINT =
        "Check your API key, base URL, and account credits in Settings, then try again."
    private const val ALLOWANCE_EXHAUSTED_TITLE = "Monthly inference allowance exhausted."
    private const val ALLOWANCE_EXHAUSTED_HINT =
        "Check your Enclave Cloud plan in Settings, or wait for your monthly allowance to reset, then try again."

    private const val PROVIDER_DOWN_SNACKBAR_MESSAGE =
        "This model's providers are unavailable right now."

    /**
     * Title and hint shown for one failure kind, plus the ENC-1073 snackbar
     * override message (provider kinds only) and the notice action the
     * snackbar offers beside Ok (null = Ok only).
     */
    data class Copy(
        val title: String,
        val hint: String? = null,
        val snackbarMessage: String? = null,
        val noticeAction: ChatNoticeAction? = null,
    )

    fun copyFor(
        kind: ChatInferenceFailureKind,
        providerDetail: String?,
    ): Copy {
        val default = copyFor(kind)
        val title = providerDetail?.takeIf { it.isNotBlank() } ?: default.title
        return default.copy(title = title)
    }

    private val COPY_BY_KIND: Map<ChatInferenceFailureKind, Copy> =
        mapOf(
            ChatInferenceFailureKind.GENERIC to
                Copy(title = GENERIC_TITLE, hint = GENERIC_HINT, noticeAction = ChatNoticeAction.RETRY),
            ChatInferenceFailureKind.UNKNOWN to
                Copy(title = GENERIC_TITLE, hint = GENERIC_HINT, noticeAction = ChatNoticeAction.RETRY),
            ChatInferenceFailureKind.CREDENTIAL_VAULT_REQUIRED to
                Copy(
                    title = "Model or key not configured.",
                    hint = "Check your model assignment and vault key in Settings, then try again.",
                ),
            ChatInferenceFailureKind.UNAUTHENTICATED to
                Copy(
                    title = "Sign in to continue.",
                    hint = "Check your account in Settings and try again.",
                ),
            ChatInferenceFailureKind.ENTITLEMENT_REQUIRED to
                Copy(
                    title = "Your plan doesn't include this model.",
                    hint = "Check your Enclave Cloud plan in Settings to continue.",
                    noticeAction = ChatNoticeAction.UPGRADE,
                ),
            ChatInferenceFailureKind.NETWORK_OFFLINE to
                Copy(
                    title = "Couldn't reach the model.",
                    hint = "Check your connection, then retry.",
                    noticeAction = ChatNoticeAction.RETRY,
                ),
            ChatInferenceFailureKind.TOOL_BLOCKED to
                Copy(
                    title = "Action blocked.",
                    hint = "Retry or adjust your request.",
                    noticeAction = ChatNoticeAction.RETRY,
                ),
            ChatInferenceFailureKind.PROMPT_TOO_LARGE to
                Copy(
                    title = PROMPT_TOO_LARGE_TITLE,
                    hint = "Shorten your message or start a new chat, then try again.",
                ),
            ChatInferenceFailureKind.BUSY to
                Copy(title = BUSY_TITLE),
            ChatInferenceFailureKind.DECRYPT_FAILURE to
                Copy(title = MODEL_SETTINGS_DECRYPT_MESSAGE),
            ChatInferenceFailureKind.RATE_LIMITED to
                Copy(
                    title = "Rate limit exceeded.",
                    hint = RATE_LIMIT_HINT,
                    noticeAction = ChatNoticeAction.RETRY,
                ),
            ChatInferenceFailureKind.AUTH_FAILURE to
                Copy(
                    title = "Authentication failed with your model provider.",
                    hint = "Check your API key in Settings and try again.",
                ),
            ChatInferenceFailureKind.ACCESS_DENIED to
                Copy(
                    title = "Access denied by your model provider.",
                    hint = "Your API key may not have permission for this model.",
                ),
            ChatInferenceFailureKind.ENDPOINT_NOT_FOUND to
                Copy(
                    title = "The model endpoint was not found.",
                    hint = "Check the Base URL in your provider settings.",
                ),
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE to
                Copy(
                    title = "The model provider is unavailable.",
                    hint = RETRY_EXHAUSTED_FALLBACK_HINT,
                    snackbarMessage = PROVIDER_DOWN_SNACKBAR_MESSAGE,
                    noticeAction = ChatNoticeAction.RETRY,
                ),
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED to
                Copy(
                    title = RETRY_EXHAUSTED_FALLBACK_TITLE,
                    hint = RETRY_EXHAUSTED_FALLBACK_HINT,
                    snackbarMessage = PROVIDER_DOWN_SNACKBAR_MESSAGE,
                    noticeAction = ChatNoticeAction.RETRY,
                ),
            ChatInferenceFailureKind.TRANSPORT_FAILURE to
                Copy(
                    title = "Your model provider is temporarily unavailable.",
                    hint = "Try again in a few moments.",
                    snackbarMessage = PROVIDER_DOWN_SNACKBAR_MESSAGE,
                    noticeAction = ChatNoticeAction.RETRY,
                ),
            ChatInferenceFailureKind.INVALID_REQUEST to
                Copy(
                    title = "The model provider rejected this request.",
                    hint = "Check the model name and your recent conversation, then try again.",
                ),
            ChatInferenceFailureKind.AGENT_LIMIT to
                Copy(
                    title = "This task ran longer than the agent can handle in one turn.",
                    hint = "Try breaking the request into smaller steps.",
                ),
            ChatInferenceFailureKind.TOKEN_LIMIT to
                Copy(
                    title = "The response hit the model token limit.",
                    hint = "Shorten your prompt or start a new message and try again.",
                ),
            ChatInferenceFailureKind.AGENT_INTERNAL to
                Copy(title = GENERIC_TITLE, hint = GENERIC_HINT),
            ChatInferenceFailureKind.MODEL_STOPPED to
                Copy(
                    title = "The model stopped before finishing its response.",
                    hint = GENERIC_HINT,
                ),
            ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED to
                Copy(
                    title = ALLOWANCE_EXHAUSTED_TITLE,
                    hint = ALLOWANCE_EXHAUSTED_HINT,
                    noticeAction = ChatNoticeAction.UPGRADE,
                ),
        )

    fun copyFor(kind: ChatInferenceFailureKind): Copy = COPY_BY_KIND.getValue(kind)

    /** Default kind for a bare category (snapshots recorded before kinds existed). */
    fun kindForCategory(category: ChatInferenceErrorCategory): ChatInferenceFailureKind =
        category.failureKind
}
