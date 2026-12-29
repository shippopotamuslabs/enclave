package com.browntowndev.enclave.feature.history

import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.ChatId
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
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

        assertTrue(historyChat.isSyncing, "Expected isSyncing=true to be forwarded")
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

        assertFalse(historyChat.isSyncing, "Expected isSyncing=false to be forwarded")
    }

    @Test
    fun `toHistoryChat todayDate carries Today prefix`() {
        val formatted = chatWithLastModified(Date()).toHistoryChat().lastMessageDateTime

        assertTrue(formatted.startsWith("Today, "), "Expected Today prefix, was: $formatted")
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

        assertTrue(formatted.startsWith("Yesterday, "), "Expected Yesterday prefix, was: $formatted")
    }

    @Test
    fun `toHistoryChat epochDate falls back to full date with year`() {
        val formatted = chatWithLastModified(Date(0)).toHistoryChat().lastMessageDateTime

        assertTrue(
            formatted.endsWith(", 1969") || formatted.endsWith(", 1970"),
            "Expected epoch year suffix, was: $formatted",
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

class HistoryDocumentMapperTest {
    @org.junit.jupiter.api.Test
    fun `toHistoryDocument derives meta badge icon and scale from the item`() {
        val now = 1_700_000_000_000L
        val item =
            com.browntowndev.enclave.domain.model.library.LibraryItem(
                id = "doc-1",
                title = "Report.pdf",
                mimeType = "application/pdf",
                sizeBytes = 1_200_000L,
                segment = com.browntowndev.enclave.domain.model.library.LibrarySegment.DOCUMENTS,
                pinnedInLibrary = true,
                pinnedToHistory = true,
                createdAt = now - 3_600_000L,
                modifiedAt = now - 3_600_000L,
                provenance =
                    com.browntowndev.enclave.domain.model.library.LibraryProvenance(
                        sourceKind = com.browntowndev.enclave.domain.model.library.LibrarySourceKind.DOCGEN,
                    ),
            )

        val document = item.toHistoryDocument(now)

        org.junit.jupiter.api.Assertions.assertEquals("doc-1", document.id)
        org.junit.jupiter.api.Assertions.assertTrue(document.rowState.metaLine.contains("PDF"), document.rowState.metaLine)
        org.junit.jupiter.api.Assertions.assertEquals("PDF", document.rowState.badgeLabel)
        org.junit.jupiter.api.Assertions.assertEquals(
            androidx.compose.ui.layout.ContentScale.Fit,
            document.rowState.contentScale,
        )
        org.junit.jupiter.api.Assertions.assertFalse(document.rowState.showPinBadge)
    }
}
