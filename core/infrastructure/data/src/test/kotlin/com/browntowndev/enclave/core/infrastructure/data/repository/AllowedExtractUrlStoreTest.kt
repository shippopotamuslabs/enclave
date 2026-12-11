package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.domain.model.chat.ChatId
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AllowedExtractUrlStoreTest {
    @Test
    fun `allows registered user or search urls and rejects fabricated or query tampered urls`() {
        val store = AllowedExtractUrlStore()
        val chatId = ChatId("chat-1")

        store.registerUrlsFromText(chatId, "Please summarize https://docs.example.com/guide#top")
        store.registerUrls(chatId, listOf("https://news.example.org/post?id=7"))

        assertTrue(store.isAllowed(chatId, "https://DOCS.example.com:443/guide"))
        assertTrue(store.isAllowed(chatId, "https://news.example.org/post?id=7"))
        assertFalse(store.isAllowed(chatId, "https://news.example.org/post?id=7&leak=secret"))
        assertFalse(store.isAllowed(chatId, "https://attacker.example.net/exfil?q=vault"))
    }

    @Test
    fun `isolates chats while allowing ephemeral pre-chat urls within session`() {
        val store = AllowedExtractUrlStore()
        val chatA = ChatId("chat-a")
        val chatB = ChatId("chat-b")

        store.registerUrls(chatA, listOf("https://only-a.example.com/page"))
        store.registerUrlsFromText(null, "Check https://ephemeral.example.com/start")

        assertTrue(store.isAllowed(chatA, "https://only-a.example.com/page"))
        assertFalse(store.isAllowed(chatB, "https://only-a.example.com/page"))
        assertTrue(store.isAllowed(chatA, "https://ephemeral.example.com/start"))

        store.clearChat(chatA)
        assertFalse(store.isAllowed(chatA, "https://only-a.example.com/page"))
    }

    @Test
    fun `bounds stored chats and urls per chat with lru eviction`() {
        val store = AllowedExtractUrlStore()
        val firstChat = ChatId("chat-0")
        store.registerUrls(firstChat, listOf("https://evicted.example.com/0"))

        for (index in 1..35) {
            store.registerUrls(ChatId("chat-$index"), listOf("https://kept.example.com/$index"))
        }

        assertFalse(store.isAllowed(firstChat, "https://evicted.example.com/0"))
        assertTrue(store.isAllowed(ChatId("chat-35"), "https://kept.example.com/35"))

        val fullChat = ChatId("chat-full")
        for (index in 0..260) {
            store.registerUrls(fullChat, listOf("https://item.example.com/$index"))
        }
        assertFalse(store.isAllowed(fullChat, "https://item.example.com/0"))
        assertTrue(store.isAllowed(fullChat, "https://item.example.com/260"))
    }
}
