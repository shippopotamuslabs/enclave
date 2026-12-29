package com.browntowndev.enclave.feature.history

import androidx.compose.ui.layout.ContentScale
import com.browntowndev.enclave.core.ui.component.LibraryDocumentListRowState
import com.browntowndev.enclave.core.ui.component.toDocumentListRowState
import com.browntowndev.enclave.core.ui.component.libraryMetaLine
import com.browntowndev.enclave.core.ui.component.libraryPreviewBadgeLabelFor
import com.browntowndev.enclave.core.ui.component.libraryPreviewTileIconFor
import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryPreviewKind
import com.browntowndev.enclave.domain.model.library.LibraryPreviewPolicy
import com.browntowndev.enclave.domain.util.formatTimeOfDay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/**
 * Maps domain Chat model to presentation HistoryChat model.
 */
fun Chat.toHistoryChat(): HistoryChat =
    HistoryChat(
        id = id.value,
        name = name,
        lastMessageDateTime = formatLastModified(lastModified),
        isPinned = pinned,
        isSyncing = isSyncing,
    )

/**
 * Formats a Date to a human-readable string for display in the history list.
 * Single java.time model (ENC-774): day decisions derive from the same
 * [LocalDateTime] used for formatting, in the default zone.
 */
private fun formatLastModified(date: Date): String {
    val dateTime = LocalDateTime.ofInstant(date.toInstant(), ZoneId.systemDefault())
    val localDate = dateTime.toLocalDate()
    val today = LocalDate.now()

    return when (localDate) {
        today -> "Today, ${formatTimeOfDay(dateTime)}"
        today.minusDays(1) -> "Yesterday, ${formatTimeOfDay(dateTime)}"
        else ->
            if (localDate.year == today.year) {
                DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.getDefault()).format(dateTime)
            } else {
                DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()).format(dateTime)
            }
    }
}

/**
 * Maps a pinned-to-History document to its list row (ENC-1095), deriving
 * meta/badge/scale exactly like the Library Documents segment (ENC-1086).
 */
fun LibraryItem.toHistoryDocument(nowMillis: Long): HistoryDocumentUi =
    HistoryDocumentUi(
        id = id,
        // No pin badge in History: the section itself is the pin signal, and
        // the row badge means pinned-in-Library there (ENC-1095).
        rowState = toDocumentListRowState(nowMillis).copy(showPinBadge = false),
    )
