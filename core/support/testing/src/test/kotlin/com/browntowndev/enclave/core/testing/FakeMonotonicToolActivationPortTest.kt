package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.chat.ChatId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Characterization for [FakeMonotonicToolActivationPort] (ENC-942 dedupe):
 * the fake must keep the exact contract of the production
 * `InMemoryMonotonicToolActivationStore` — monotonic per-chat accumulation,
 * empty-record no-op, snapshot reads, and per-chat clear.
 */
class FakeMonotonicToolActivationPortTest {
    @Test
    fun activatedNames_returns_empty_for_fresh_chatId() {
        val store = FakeMonotonicToolActivationPort()
        assertTrue(store.activatedNames(ChatId("chat-1")).isEmpty())
    }

    @Test
    fun recordActivation_merges_names_across_calls() {
        val store = FakeMonotonicToolActivationPort()
        store.recordActivation(ChatId("chat-1"), setOf("tool_a"))
        store.recordActivation(ChatId("chat-1"), setOf("tool_b", "tool_a"))
        assertEquals(setOf("tool_a", "tool_b"), store.activatedNames(ChatId("chat-1")))
    }

    @Test
    fun recordActivation_with_empty_set_is_a_noop() {
        val store = FakeMonotonicToolActivationPort()
        store.recordActivation(ChatId("chat-1"), emptySet())
        assertTrue(store.activatedNames(ChatId("chat-1")).isEmpty())

        store.recordActivation(ChatId("chat-1"), setOf("tool_a"))
        store.recordActivation(ChatId("chat-1"), emptySet())
        assertEquals(setOf("tool_a"), store.activatedNames(ChatId("chat-1")))
    }

    @Test
    fun activations_isolated_across_chat_ids() {
        val store = FakeMonotonicToolActivationPort()
        store.recordActivation(ChatId("chat-1"), setOf("tool_a"))
        assertTrue(store.activatedNames(ChatId("chat-2")).isEmpty())
    }

    @Test
    fun activatedNames_returns_a_snapshot_copy() {
        val store = FakeMonotonicToolActivationPort()
        store.recordActivation(ChatId("chat-1"), setOf("tool_a"))
        val snapshot = store.activatedNames(ChatId("chat-1"))

        store.recordActivation(ChatId("chat-1"), setOf("tool_b"))

        assertEquals(setOf("tool_a"), snapshot)
        assertEquals(setOf("tool_a", "tool_b"), store.activatedNames(ChatId("chat-1")))
    }

    @Test
    fun clearSession_removes_record_for_chatId_only() {
        val store = FakeMonotonicToolActivationPort()
        store.recordActivation(ChatId("chat-1"), setOf("tool_a"))
        store.recordActivation(ChatId("chat-2"), setOf("tool_b"))

        store.clearSession(ChatId("chat-1"))

        assertTrue(store.activatedNames(ChatId("chat-1")).isEmpty())
        assertEquals(setOf("tool_b"), store.activatedNames(ChatId("chat-2")))
    }
}
