package com.browntowndev.enclave.feature.history

import com.browntowndev.enclave.domain.model.chat.Chat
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
    val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())

    return when (localDate) {
        today -> "Today, ${timeFormat.format(dateTime)}"
        today.minusDays(1) -> "Yesterday, ${timeFormat.format(dateTime)}"
        else ->
            if (localDate.year == today.year) {
                DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.getDefault()).format(dateTime)
            } else {
                DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()).format(dateTime)
            }
    }
}
