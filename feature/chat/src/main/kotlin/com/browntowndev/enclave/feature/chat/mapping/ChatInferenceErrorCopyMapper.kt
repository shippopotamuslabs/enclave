package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind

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

    /** Title and hint shown for one failure kind. */
    data class Copy(
        val title: String,
        val hint: String? = null,
    )

    fun copyFor(
        kind: ChatInferenceFailureKind,
        providerDetail: String?,
    ): Copy {
        val default = copyFor(kind)
        val title = providerDetail?.takeIf { it.isNotBlank() } ?: default.title
        return Copy(title = title, hint = default.hint)
    }

    private val COPY_BY_KIND: Map<ChatInferenceFailureKind, Copy> =
        mapOf(
            ChatInferenceFailureKind.GENERIC to
                Copy(title = GENERIC_TITLE, hint = GENERIC_HINT),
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
                Copy(title = "Rate limit exceeded.", hint = RATE_LIMIT_HINT),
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
                ),
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED to
                Copy(
                    title = RETRY_EXHAUSTED_FALLBACK_TITLE,
                    hint = RETRY_EXHAUSTED_FALLBACK_HINT,
                ),
            ChatInferenceFailureKind.TRANSPORT_FAILURE to
                Copy(
                    title = "Your model provider is temporarily unavailable.",
                    hint = "Try again in a few moments.",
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
        )

    fun copyFor(kind: ChatInferenceFailureKind): Copy = COPY_BY_KIND.getValue(kind)

    /** Renders one failure the way the former accumulated message text read. */
    fun formatForMessage(
        kind: ChatInferenceFailureKind,
        providerDetail: String?,
    ): String {
        val copy = copyFor(kind, providerDetail)
        return listOfNotNull(
            copy.title.takeIf { it.isNotBlank() },
            copy.hint?.takeIf { it.isNotBlank() },
        ).joinToString(separator = "\n\n")
    }

    private val KIND_BY_CATEGORY: Map<ChatInferenceErrorCategory, ChatInferenceFailureKind> =
        mapOf(
            ChatInferenceErrorCategory.GENERIC to ChatInferenceFailureKind.GENERIC,
            ChatInferenceErrorCategory.PROMPT_TOO_LARGE to ChatInferenceFailureKind.PROMPT_TOO_LARGE,
            ChatInferenceErrorCategory.BUSY to ChatInferenceFailureKind.BUSY,
            ChatInferenceErrorCategory.DECRYPT_FAILURE to ChatInferenceFailureKind.DECRYPT_FAILURE,
            ChatInferenceErrorCategory.RATE_LIMITED to ChatInferenceFailureKind.RATE_LIMITED,
            ChatInferenceErrorCategory.AUTH_FAILURE to ChatInferenceFailureKind.AUTH_FAILURE,
            ChatInferenceErrorCategory.ACCESS_DENIED to ChatInferenceFailureKind.ACCESS_DENIED,
            ChatInferenceErrorCategory.ENDPOINT_NOT_FOUND to ChatInferenceFailureKind.ENDPOINT_NOT_FOUND,
            ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE to ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
            ChatInferenceErrorCategory.TRANSPORT_FAILURE to ChatInferenceFailureKind.TRANSPORT_FAILURE,
            ChatInferenceErrorCategory.INVALID_REQUEST to ChatInferenceFailureKind.INVALID_REQUEST,
            ChatInferenceErrorCategory.AGENT_LIMIT to ChatInferenceFailureKind.AGENT_LIMIT,
            ChatInferenceErrorCategory.TOKEN_LIMIT to ChatInferenceFailureKind.TOKEN_LIMIT,
            ChatInferenceErrorCategory.AGENT_INTERNAL to ChatInferenceFailureKind.AGENT_INTERNAL,
        )

    /** Default kind for a bare category (snapshots recorded before kinds existed). */
    fun kindForCategory(category: ChatInferenceErrorCategory): ChatInferenceFailureKind =
        KIND_BY_CATEGORY.getValue(category)
}
