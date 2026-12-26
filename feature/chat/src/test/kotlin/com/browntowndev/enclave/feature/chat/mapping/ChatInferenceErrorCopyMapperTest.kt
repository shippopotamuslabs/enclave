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
    @Test
    fun `provider detail becomes the title with the kind hint retained`() {
        val copy =
            ChatInferenceErrorCopyMapper.copyFor(
                ChatInferenceFailureKind.AUTH_FAILURE,
                "Unauthorized",
            )

        assertEquals("Unauthorized", copy.title)
        assertEquals("Check your API key in Settings and try again.", copy.hint)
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
    fun `every ChatInferenceFailureKind has mapped copy`() {
        ChatInferenceFailureKind.entries.forEach { kind ->
            val copy = ChatInferenceErrorCopyMapper.copyFor(kind)
            assertTrue(copy.title.isNotBlank(), "Missing title for $kind")
        }
        assertEquals(
            "Model or key not configured.",
            ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.CREDENTIAL_VAULT_REQUIRED).title,
        )
        assertEquals(
            "Your plan doesn't include this model.",
            ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.ENTITLEMENT_REQUIRED).title,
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
