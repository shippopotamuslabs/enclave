package com.browntowndev.enclave.feature.history

import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.ChatId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Date

class HistoryMappersTest {
    @Test
    fun `toHistoryChat syncingChat forwardsIsSyncingTrue`() {
        val chat =
            Chat(
                id = ChatId("chat-1"),
                name = "Syncing...",
                created = Date(0),
                lastModified = Date(0),
                pinned = false,
                isSyncing = true,
            )

        val historyChat = chat.toHistoryChat()

        assertTrue("Expected isSyncing=true to be forwarded", historyChat.isSyncing)
    }

    @Test
    fun `toHistoryChat normalChat isSyncingFalse`() {
        val chat =
            Chat(
                id = ChatId("chat-2"),
                name = "Normal Chat",
                created = Date(1_000_000L),
                lastModified = Date(1_000_000L),
                pinned = false,
                isSyncing = false,
            )

        val historyChat = chat.toHistoryChat()

        assertFalse("Expected isSyncing=false to be forwarded", historyChat.isSyncing)
    }

    @Test
    fun `toHistoryChat todayDate carries Today prefix`() {
        val formatted = chatWithLastModified(Date()).toHistoryChat().lastMessageDateTime

        assertTrue("Expected Today prefix, was: $formatted", formatted.startsWith("Today, "))
    }

    @Test
    fun `toHistoryChat yesterdayDate carries Yesterday prefix`() {
        val yesterdayNoon =
            Calendar
                .getInstance()
                .apply {
                    add(Calendar.DAY_OF_YEAR, -1)
                    set(Calendar.HOUR_OF_DAY, 12)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                }.time

        val formatted = chatWithLastModified(yesterdayNoon).toHistoryChat().lastMessageDateTime

        assertTrue("Expected Yesterday prefix, was: $formatted", formatted.startsWith("Yesterday, "))
    }

    @Test
    fun `toHistoryChat epochDate falls back to full date with year`() {
        val formatted = chatWithLastModified(Date(0)).toHistoryChat().lastMessageDateTime

        assertTrue(
            "Expected epoch year suffix, was: $formatted",
            formatted.endsWith(", 1969") || formatted.endsWith(", 1970"),
        )
    }

    private fun chatWithLastModified(lastModified: Date) =
        Chat(
            id = ChatId("chat-1"),
            name = "Chat",
            created = lastModified,
            lastModified = lastModified,
            pinned = false,
            isSyncing = false,
        )
}
