package com.browntowndev.enclave.feature.history

import com.browntowndev.enclave.domain.model.chat.Chat
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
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
 */
private fun formatLastModified(date: Date): String {
    val dateCal = Calendar.getInstance().apply { time = date }
    val todayCal = Calendar.getInstance()

    val instant = date.toInstant()
    val zone = ZoneId.systemDefault()
    return when {
        isSameDay(dateCal, todayCal) -> {
            val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()).withZone(zone)
            "Today, ${timeFormat.format(instant)}"
        }
        isYesterday(dateCal, todayCal) -> {
            val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()).withZone(zone)
            "Yesterday, ${timeFormat.format(instant)}"
        }
        isSameYear(dateCal, todayCal) -> {
            val dateFormat = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.getDefault()).withZone(zone)
            dateFormat.format(instant)
        }
        else -> {
            val dateFormat = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()).withZone(zone)
            dateFormat.format(instant)
        }
    }
}

private fun isSameDay(
    cal1: Calendar,
    cal2: Calendar,
): Boolean =
    cal1.get(Calendar.YEAR) == cal2.get(Calendar.YEAR) &&
        cal1.get(Calendar.DAY_OF_YEAR) == cal2.get(Calendar.DAY_OF_YEAR)

private fun isYesterday(
    date: Calendar,
    today: Calendar,
): Boolean {
    val yesterday = today.clone() as Calendar
    yesterday.add(Calendar.DAY_OF_YEAR, -1)
    return isSameDay(date, yesterday)
}

private fun isSameYear(
    cal1: Calendar,
    cal2: Calendar,
): Boolean = cal1.get(Calendar.YEAR) == cal2.get(Calendar.YEAR)
