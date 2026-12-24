package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

/**
 * Every expected string below is verbatim from the former domain
 * `ChatInferenceUserErrorMapper` / decrypt exception copy (ENC-275):
 * relocation only, no rewording.
 */
class ChatInferenceErrorCopyMapperTest {
    @ParameterizedTest
    @MethodSource("defaultFormats")
    fun `formats each kind with its former verbatim copy`(
        kind: ChatInferenceFailureKind,
        expectedFormat: String,
    ) {
        assertEquals(expectedFormat, ChatInferenceErrorCopyMapper.formatForMessage(kind, null))
    }

    @Test
    fun `provider detail becomes the title with the kind hint retained`() {
        val copy =
            ChatInferenceErrorCopyMapper.copyFor(
                ChatInferenceFailureKind.AUTH_FAILURE,
                "Unauthorized",
            )

        assertEquals("Unauthorized", copy.title)
        assertEquals("Check your API key in Settings and try again.", copy.hint)
        assertEquals(
            "Unauthorized\n\nCheck your API key in Settings and try again.",
            ChatInferenceErrorCopyMapper.formatForMessage(
                ChatInferenceFailureKind.AUTH_FAILURE,
                "Unauthorized",
            ),
        )
    }

    @Test
    fun `allowance detail keeps the plan hint and generic detail keeps the api key hint`() {
        val allowance =
            ChatInferenceErrorCopyMapper.copyFor(
                ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED,
                "Monthly inference allowance exhausted.",
            )

        assertEquals("Monthly inference allowance exhausted.", allowance.title)
        assertEquals(
            "Check your Enclave Cloud plan in Settings, or wait for your monthly allowance to reset, then try again.",
            allowance.hint,
        )
        assertFalse(allowance.hint.orEmpty().contains("API key"))

        val generic =
            ChatInferenceErrorCopyMapper.copyFor(
                ChatInferenceFailureKind.GENERIC,
                "Provider exploded",
            )

        assertEquals("Provider exploded", generic.title)
        assertEquals(GENERIC_HINT, generic.hint)
        assertTrue(generic.hint.orEmpty().contains("API key"))
    }

    @Test
    fun `blank provider detail falls back to the default title`() {
        val copy = ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.RATE_LIMITED, "  ")

        assertEquals("Rate limit exceeded.", copy.title)
    }

    @Test
    fun `decrypt failure copy is the former vault unlock message verbatim`() {
        assertEquals(
            "Could not read your model settings. Unlock your vault with your password and try again.",
            ChatInferenceErrorCopyMapper.MODEL_SETTINGS_DECRYPT_MESSAGE,
        )
        assertEquals(
            ChatInferenceErrorCopyMapper.MODEL_SETTINGS_DECRYPT_MESSAGE,
            ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.DECRYPT_FAILURE).title,
        )
    }

    @Test
    fun `prompt too large title is verbatim`() {
        assertEquals(
            "Your prompt is too large for this model.",
            ChatInferenceErrorCopyMapper.PROMPT_TOO_LARGE_TITLE,
        )
    }

    @ParameterizedTest
    @MethodSource("categoryKinds")
    fun `category fallback resolves to its default kind`(
        category: ChatInferenceErrorCategory,
        expectedKind: ChatInferenceFailureKind,
    ) {
        assertEquals(expectedKind, ChatInferenceErrorCopyMapper.kindForCategory(category))
    }

    companion object {
        private const val GENERIC_HINT =
            "Please try again. If you use a cloud provider, check your API key and settings."
        private const val RATE_LIMIT_HINT =
            "If you are on a subscription plan, your usage limits may have been exceeded, " +
                "or the provider is rejecting too many requests. Wait for your limit to reset or check your account."
        private const val RETRY_HINT =
            "Check your API key, base URL, and account credits in Settings, then try again."
        private const val ALLOWANCE_HINT =
            "Check your Enclave Cloud plan in Settings, or wait for your monthly allowance to reset, then try again."

        @JvmStatic
        fun defaultFormats(): List<Arguments> =
            listOf(
                Arguments.of(
                    ChatInferenceFailureKind.GENERIC,
                    "Something went wrong.\n\n$GENERIC_HINT",
                ),
                Arguments.of(
                    ChatInferenceFailureKind.PROMPT_TOO_LARGE,
                    "Your prompt is too large for this model.\n\n" +
                        "Shorten your message or start a new chat, then try again.",
                ),
                Arguments.of(
                    ChatInferenceFailureKind.BUSY,
                    "Another message is in progress. Please wait until it completes.",
                ),
                Arguments.of(
                    ChatInferenceFailureKind.DECRYPT_FAILURE,
                    "Could not read your model settings. Unlock your vault with your password and try again.",
                ),
                Arguments.of(
                    ChatInferenceFailureKind.RATE_LIMITED,
                    "Rate limit exceeded.\n\n$RATE_LIMIT_HINT",
                ),
                Arguments.of(
                    ChatInferenceFailureKind.AUTH_FAILURE,
                    "Authentication failed with your model provider.\n\n" +
                        "Check your API key in Settings and try again.",
                ),
                Arguments.of(
                    ChatInferenceFailureKind.ACCESS_DENIED,
                    "Access denied by your model provider.\n\n" +
                        "Your API key may not have permission for this model.",
                ),
                Arguments.of(
                    ChatInferenceFailureKind.ENDPOINT_NOT_FOUND,
                    "The model endpoint was not found.\n\n" +
                        "Check the Base URL in your provider settings.",
                ),
                Arguments.of(
                    ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
                    "The model provider is unavailable.\n\n$RETRY_HINT",
                ),
                Arguments.of(
                    ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
                    "The model provider failed after several retry attempts.\n\n$RETRY_HINT",
                ),
                Arguments.of(
                    ChatInferenceFailureKind.TRANSPORT_FAILURE,
                    "Your model provider is temporarily unavailable.\n\nTry again in a few moments.",
                ),
                Arguments.of(
                    ChatInferenceFailureKind.INVALID_REQUEST,
                    "The model provider rejected this request.\n\n" +
                        "Check the model name and your recent conversation, then try again.",
                ),
                Arguments.of(
                    ChatInferenceFailureKind.AGENT_LIMIT,
                    "This task ran longer than the agent can handle in one turn.\n\n" +
                        "Try breaking the request into smaller steps.",
                ),
                Arguments.of(
                    ChatInferenceFailureKind.TOKEN_LIMIT,
                    "The response hit the model token limit.\n\n" +
                        "Shorten your prompt or start a new message and try again.",
                ),
                Arguments.of(
                    ChatInferenceFailureKind.AGENT_INTERNAL,
                    "Something went wrong.\n\n$GENERIC_HINT",
                ),
                Arguments.of(
                    ChatInferenceFailureKind.MODEL_STOPPED,
                    "The model stopped before finishing its response.\n\n$GENERIC_HINT",
                ),
                Arguments.of(
                    ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED,
                    "Monthly inference allowance exhausted.\n\n$ALLOWANCE_HINT",
                ),
            )

        @JvmStatic
        fun categoryKinds(): List<Arguments> =
            listOf(
                Arguments.of(ChatInferenceErrorCategory.GENERIC, ChatInferenceFailureKind.GENERIC),
                Arguments.of(
                    ChatInferenceErrorCategory.PROMPT_TOO_LARGE,
                    ChatInferenceFailureKind.PROMPT_TOO_LARGE,
                ),
                Arguments.of(ChatInferenceErrorCategory.BUSY, ChatInferenceFailureKind.BUSY),
                Arguments.of(
                    ChatInferenceErrorCategory.DECRYPT_FAILURE,
                    ChatInferenceFailureKind.DECRYPT_FAILURE,
                ),
                Arguments.of(ChatInferenceErrorCategory.RATE_LIMITED, ChatInferenceFailureKind.RATE_LIMITED),
                Arguments.of(ChatInferenceErrorCategory.AUTH_FAILURE, ChatInferenceFailureKind.AUTH_FAILURE),
                Arguments.of(ChatInferenceErrorCategory.ACCESS_DENIED, ChatInferenceFailureKind.ACCESS_DENIED),
                Arguments.of(
                    ChatInferenceErrorCategory.ENDPOINT_NOT_FOUND,
                    ChatInferenceFailureKind.ENDPOINT_NOT_FOUND,
                ),
                Arguments.of(
                    ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE,
                    ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
                ),
                Arguments.of(
                    ChatInferenceErrorCategory.TRANSPORT_FAILURE,
                    ChatInferenceFailureKind.TRANSPORT_FAILURE,
                ),
                Arguments.of(
                    ChatInferenceErrorCategory.INVALID_REQUEST,
                    ChatInferenceFailureKind.INVALID_REQUEST,
                ),
                Arguments.of(ChatInferenceErrorCategory.AGENT_LIMIT, ChatInferenceFailureKind.AGENT_LIMIT),
                Arguments.of(ChatInferenceErrorCategory.TOKEN_LIMIT, ChatInferenceFailureKind.TOKEN_LIMIT),
                Arguments.of(ChatInferenceErrorCategory.AGENT_INTERNAL, ChatInferenceFailureKind.AGENT_INTERNAL),
            )
    }
}
