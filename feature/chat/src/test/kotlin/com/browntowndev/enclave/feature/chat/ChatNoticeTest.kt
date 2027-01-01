package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.feature.chat.mapping.ChatTurnErrorAction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChatNoticeTest {
    @Test
    fun `provider down kinds map to Pick another model`() {
        listOf(
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
        ).forEach { kind ->
            assertEquals("This model is unavailable", ChatNoticeMapper.titleFor(kind), kind.name)
            assertEquals(ChatTurnErrorAction.PICK_ANOTHER_MODEL, ChatNoticeMapper.actionFor(kind), kind.name)
        }
    }

    @Test
    fun `credential vault kind maps to Open Settings`() {
        val notice =
            ChatNoticeMapper.noticeFor(
                id = 1L,
                kind = ChatInferenceFailureKind.CREDENTIAL_VAULT_REQUIRED,
                retryText = "hi",
            )
        assertEquals("Can't access this provider's key", notice.title)
        assertEquals(ChatTurnErrorAction.OPEN_SETTINGS, notice.action)
    }

    @Test
    fun `allowance exhausted maps to Upgrade`() {
        assertEquals(ChatTurnErrorAction.UPGRADE, ChatNoticeMapper.actionFor(ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED))
        assertEquals("Monthly cloud limit reached", ChatNoticeMapper.titleFor(ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED))
    }

    @Test
    fun `partial stream overrides title and body to keep partial output`() {
        val notice =
            ChatNoticeMapper.noticeFor(
                id = 9L,
                kind = ChatInferenceFailureKind.TRANSPORT_FAILURE,
                retryText = "hi",
                context = ChatNoticeContext(targetMessageId = "assistant-1", isPartialStream = true),
            )
        assertEquals("The response didn't finish", notice.title)
        assertTrue(notice.body.contains("partial text stays above"))
        assertEquals(ChatTurnErrorAction.RETRY, notice.action)
        assertEquals("assistant-1", notice.targetMessageId)
    }

    @Test
    fun `queue keeps arrival order, dismisses card without removing retry state, and removes by id`() {
        val first = ChatNoticeMapper.noticeFor(1L, ChatInferenceFailureKind.TRANSPORT_FAILURE, "hi")
        val second = ChatNoticeMapper.noticeFor(2L, ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED, null)
        var queue = ChatNoticeQueue.enqueue(emptyList(), listOf(first))
        queue = ChatNoticeQueue.enqueue(queue, listOf(second, first.copy(title = "duplicate")))
        assertEquals(listOf(first, second), queue)

        val dismissed = ChatNoticeQueue.dismissCard(queue, first.id)
        assertTrue(dismissed.first().cardDismissed)
        assertEquals(first.retryText, dismissed.first().retryText)

        assertEquals(listOf(second), ChatNoticeQueue.remove(dismissed, first.id))
    }

    @Test
    fun `retry kind with null or blank retry text suppresses Retry action`() {
        assertNull(ChatNoticeMapper.noticeFor(1L, ChatInferenceFailureKind.TRANSPORT_FAILURE, null).action)
        assertNull(ChatNoticeMapper.noticeFor(2L, ChatInferenceFailureKind.GENERIC, "  ").action)
        assertEquals(
            ChatTurnErrorAction.RETRY,
            ChatNoticeMapper.noticeFor(3L, ChatInferenceFailureKind.GENERIC, "try again").action,
        )
    }

    @Test
    fun `partial stream preserves non-retry action copy and unknown reference copy`() {
        val allowance =
            ChatNoticeMapper.noticeFor(
                id = 10L,
                kind = ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED,
                retryText = "hi",
                context = ChatNoticeContext(isPartialStream = true),
            )
        assertEquals("Monthly cloud limit reached", allowance.title)
        assertEquals(ChatTurnErrorAction.UPGRADE, allowance.action)
        assertTrue(allowance.body.contains("Upgrade your plan"))
        assertTrue(allowance.body.contains("partial text stays above"))

        val unknown =
            ChatNoticeMapper.noticeFor(
                id = 11L,
                kind = ChatInferenceFailureKind.UNKNOWN,
                retryText = "hi",
                context = ChatNoticeContext(isPartialStream = true, correlationId = "ABCD-2345"),
            )
        assertTrue(unknown.body.contains("share the reference below"))
        assertTrue(unknown.body.contains("partial text stays above"))
        assertEquals("ABCD-2345", unknown.correlationId)
    }
}
