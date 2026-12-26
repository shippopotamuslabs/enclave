package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.feature.chat.mapping.ChatTurnErrorAction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

class ChatInferenceErrorCopyMapperTest {
    @Test
    fun `every failure kind maps to plain user copy without boilerplate or internal codes`() {
        ChatInferenceFailureKind.entries.forEach { kind ->
            val copy = ChatInferenceErrorCopyMapper.copyFor(kind)
            assertTrue(copy.title.isNotBlank(), "Missing title for $kind")
            assertTrue(copy.body.isNotBlank(), "Missing body for $kind")
            assertFalse(copy.body.contains("check your API key and settings", ignoreCase = true), kind.name)
            assertFalse(copy.title.contains("502"), kind.name)
            assertFalse(copy.title.contains("upstream_error"), kind.name)
            assertFalse(copy.title.contains("Agent loop failed"), kind.name)
        }
    }

    @Test
    fun `only UNKNOWN promises a correlation reference below`() {
        assertTrue(ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.UNKNOWN).body.contains("reference below"))
        assertFalse(ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.GENERIC).body.contains("reference below"))
        assertFalse(
            ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.AGENT_INTERNAL).body.contains("reference below"),
        )
    }

    @Test
    fun `key actions map to expected user recovery paths`() {
        assertEquals(
            ChatTurnErrorAction.OPEN_SETTINGS,
            ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.CREDENTIAL_VAULT_REQUIRED).action,
        )
        assertEquals(
            ChatTurnErrorAction.OPEN_SETTINGS,
            ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.UNAUTHENTICATED).action,
        )
        assertEquals(
            ChatTurnErrorAction.PICK_ANOTHER_MODEL,
            ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.PROVIDER_UNAVAILABLE).action,
        )
        assertEquals(
            ChatTurnErrorAction.PICK_ANOTHER_MODEL,
            ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED).action,
        )
        assertEquals(
            ChatTurnErrorAction.RETRY,
            ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.NETWORK_OFFLINE).action,
        )
        assertEquals(
            ChatTurnErrorAction.RETRY,
            ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.TRANSPORT_FAILURE).action,
        )
        assertEquals(
            ChatTurnErrorAction.RETRY,
            ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.UNKNOWN).action,
        )
        assertEquals(
            ChatTurnErrorAction.UPGRADE,
            ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED).action,
        )
        assertEquals(
            ChatTurnErrorAction.UPGRADE,
            ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.ENTITLEMENT_REQUIRED).action,
        )
        val entitlementCopy = ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.ENTITLEMENT_REQUIRED)
        val keyCopy = ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.KEY_NOT_PROVISIONED)
        assertEquals(ChatTurnErrorAction.RETRY, keyCopy.action)
        assertFalse(keyCopy.title == entitlementCopy.title)
        assertFalse(keyCopy.body == entitlementCopy.body)
        assertFalse(keyCopy.title.contains("plan", ignoreCase = true))
        assertFalse(keyCopy.body.contains("plan", ignoreCase = true))

        val providedModelMissing = ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.PROVIDED_MODEL_NOT_FOUND)
        assertEquals(ChatTurnErrorAction.PICK_ANOTHER_MODEL, providedModelMissing.action)
        assertFalse(providedModelMissing.title.contains("key", ignoreCase = true))
        assertFalse(providedModelMissing.body.contains("key", ignoreCase = true))

        val byokModelMissing = ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.BYOK_MODEL_NOT_FOUND)
        assertEquals(ChatTurnErrorAction.PICK_ANOTHER_MODEL, byokModelMissing.action)

        val byokUnreadable = ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.BYOK_KEY_UNREADABLE)
        val byokRejected = ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.BYOK_KEY_REJECTED)
        assertEquals(ChatTurnErrorAction.OPEN_SETTINGS, byokUnreadable.action)
        assertEquals(ChatTurnErrorAction.OPEN_SETTINGS, byokRejected.action)
        assertFalse(byokUnreadable.title == byokRejected.title)

        val providedUpstream = ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.PROVIDED_UPSTREAM_ERROR)
        val byokUpstream = ChatInferenceErrorCopyMapper.copyFor(ChatInferenceFailureKind.BYOK_UPSTREAM_ERROR)
        assertEquals(ChatTurnErrorAction.PICK_ANOTHER_MODEL, providedUpstream.action)
        assertEquals(ChatTurnErrorAction.PICK_ANOTHER_MODEL, byokUpstream.action)
        assertFalse(providedUpstream.body == byokUpstream.body)
    }

    @Test
    fun `prompt too large title and decrypt message constants are preserved`() {
        assertEquals(
            "Your prompt is too large for this model.",
            ChatInferenceErrorCopyMapper.PROMPT_TOO_LARGE_TITLE,
        )
        assertEquals(
            "Could not read your model settings. Unlock your vault with your password and try again.",
            ChatInferenceErrorCopyMapper.MODEL_SETTINGS_DECRYPT_MESSAGE,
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
        @JvmStatic
        fun categoryKinds() =
            listOf(
                Arguments.of(ChatInferenceErrorCategory.GENERIC, ChatInferenceFailureKind.GENERIC),
                Arguments.of(ChatInferenceErrorCategory.PROMPT_TOO_LARGE, ChatInferenceFailureKind.PROMPT_TOO_LARGE),
                Arguments.of(ChatInferenceErrorCategory.BUSY, ChatInferenceFailureKind.BUSY),
                Arguments.of(ChatInferenceErrorCategory.DECRYPT_FAILURE, ChatInferenceFailureKind.DECRYPT_FAILURE),
                Arguments.of(ChatInferenceErrorCategory.RATE_LIMITED, ChatInferenceFailureKind.RATE_LIMITED),
                Arguments.of(ChatInferenceErrorCategory.AUTH_FAILURE, ChatInferenceFailureKind.AUTH_FAILURE),
                Arguments.of(ChatInferenceErrorCategory.ACCESS_DENIED, ChatInferenceFailureKind.ACCESS_DENIED),
                Arguments.of(ChatInferenceErrorCategory.ENDPOINT_NOT_FOUND, ChatInferenceFailureKind.ENDPOINT_NOT_FOUND),
                Arguments.of(ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE, ChatInferenceFailureKind.PROVIDER_UNAVAILABLE),
                Arguments.of(ChatInferenceErrorCategory.TRANSPORT_FAILURE, ChatInferenceFailureKind.TRANSPORT_FAILURE),
                Arguments.of(ChatInferenceErrorCategory.INVALID_REQUEST, ChatInferenceFailureKind.INVALID_REQUEST),
                Arguments.of(ChatInferenceErrorCategory.AGENT_LIMIT, ChatInferenceFailureKind.AGENT_LIMIT),
                Arguments.of(ChatInferenceErrorCategory.TOKEN_LIMIT, ChatInferenceFailureKind.TOKEN_LIMIT),
                Arguments.of(ChatInferenceErrorCategory.AGENT_INTERNAL, ChatInferenceFailureKind.AGENT_INTERNAL),
            )
    }
}
