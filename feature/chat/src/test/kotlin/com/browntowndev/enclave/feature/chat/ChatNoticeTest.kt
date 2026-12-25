package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChatNoticeTest {
    @Test
    fun `provider down kinds map to plain copy with Retry`() {
        val kinds =
            listOf(
                ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
                ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
                ChatInferenceFailureKind.TRANSPORT_FAILURE,
            )
        kinds.forEach { kind ->
            assertEquals("This model's providers are unavailable right now.", ChatNoticeMapper.messageFor(kind), kind.name)
            assertEquals(ChatNoticeAction.RETRY, ChatNoticeMapper.actionFor(kind), kind.name)
        }
    }

    @Test
    fun `subtitle carries the copy hint under the snackbar title`() {
        // Provider kinds: snackbar title plus their existing hint as subtitle.
        val providerHint = "Check your API key, base URL, and account credits in Settings, then try again."
        listOf(
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
        ).forEach { kind ->
            val notice = ChatNoticeMapper.noticeFor(1L, kind, "hi")
            assertEquals("This model's providers are unavailable right now.", notice.message, kind.name)
            assertEquals(providerHint, notice.subtitle, kind.name)
        }
        assertEquals(
            "Try again in a few moments.",
            ChatNoticeMapper.subtitleFor(ChatInferenceFailureKind.TRANSPORT_FAILURE),
        )
        assertEquals(
            "Please try again. If you use a cloud provider, check your API key and settings.",
            ChatNoticeMapper.subtitleFor(ChatInferenceFailureKind.GENERIC),
        )
        assertEquals("Something went wrong.", ChatNoticeMapper.messageFor(ChatInferenceFailureKind.GENERIC))
        assertEquals(
            "Check your Enclave Cloud plan in Settings, or wait for your monthly allowance to reset, then try again.",
            ChatNoticeMapper.subtitleFor(ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED),
        )
        // Kinds without a hint show the title line only.
        assertNull(ChatNoticeMapper.subtitleFor(ChatInferenceFailureKind.BUSY))
        assertNull(ChatNoticeMapper.subtitleFor(ChatInferenceFailureKind.DECRYPT_FAILURE))
    }

    @Test
    fun `allowance exhausted maps to Upgrade with existing usage copy`() {
        assertEquals(ChatNoticeAction.UPGRADE, ChatNoticeMapper.actionFor(ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED))
        val message = ChatNoticeMapper.messageFor(ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED)
        assertTrue(message.startsWith("Monthly inference allowance exhausted."), message)
    }

    @Test
    fun `non-transient kinds offer Ok only`() {
        assertNull(ChatNoticeMapper.actionFor(ChatInferenceFailureKind.AUTH_FAILURE))
        assertNull(ChatNoticeMapper.actionFor(ChatInferenceFailureKind.PROMPT_TOO_LARGE))
        assertNull(ChatNoticeMapper.actionFor(ChatInferenceFailureKind.DECRYPT_FAILURE))
    }

    @Test
    fun `notice copy never carries raw kind or status text`() {
        ChatInferenceFailureKind.entries.forEach { kind ->
            val message = ChatNoticeMapper.messageFor(kind)
            assertTrue("kind=" !in message, "$kind: $message")
            assertTrue("502" !in message, "$kind: $message")
            assertTrue("Agent loop failed" !in message, "$kind: $message")
            assertTrue("upstream_error" !in message, "$kind: $message")
        }
    }

    @Test
    fun `queue keeps arrival order and dedupes by id`() {
        val first = ChatNoticeMapper.noticeFor(1L, ChatInferenceFailureKind.TRANSPORT_FAILURE, "hi")
        val second = ChatNoticeMapper.noticeFor(2L, ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED, null)
        var queue = ChatNoticeQueue.enqueue(emptyList(), listOf(first))
        queue = ChatNoticeQueue.enqueue(queue, listOf(second, first.copy(message = "duplicate")))
        assertEquals(listOf(first, second), queue)
        assertEquals(listOf(second), ChatNoticeQueue.remove(queue, first.id))
    }

    @Test
    fun `retry text is kept blank-free`() {
        val notice = ChatNoticeMapper.noticeFor(7L, ChatInferenceFailureKind.GENERIC, "  ")
        assertNull(notice.retryText)
        assertNull(notice.action)
    }

    @Test
    fun `retry kind with null or blank retry text offers Ok only`() {
        assertNull(ChatNoticeMapper.noticeFor(1L, ChatInferenceFailureKind.TRANSPORT_FAILURE, null).action)
        assertNull(ChatNoticeMapper.noticeFor(2L, ChatInferenceFailureKind.GENERIC, "  ").action)
        assertEquals(
            ChatNoticeAction.RETRY,
            ChatNoticeMapper.noticeFor(3L, ChatInferenceFailureKind.GENERIC, "try again").action,
        )
    }
}
