package com.browntowndev.enclave.core.ui.component

import com.browntowndev.enclave.domain.util.formatBytes
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val MILLIS_PER_MINUTE: Long = 60_000L

private const val MINUTES_PER_HOUR: Long = 60L

private const val HOURS_PER_DAY: Long = 24L

private const val MILLIS_PER_HOUR: Long = 3_600_000L

private const val MILLIS_PER_DAY: Long = 86_400_000L

private const val DAYS_PER_WEEK: Long = 7L

/** "Edited 2h ago" for a Library item modification time (ENC-1277). */
fun formatRelativeEdited(
    modifiedAtMillis: Long,
    nowMillis: Long,
): String {
    val diffMillis = (nowMillis - modifiedAtMillis).coerceAtLeast(0L)
    val minutes = diffMillis / MILLIS_PER_MINUTE
    val hours = diffMillis / MILLIS_PER_HOUR
    val days = diffMillis / MILLIS_PER_DAY
    return when {
        diffMillis < MILLIS_PER_MINUTE -> "Edited just now"
        minutes < MINUTES_PER_HOUR -> "Edited ${minutes}m ago"
        hours < HOURS_PER_DAY -> "Edited ${hours}h ago"
        days < DAYS_PER_WEEK -> "Edited ${days}d ago"
        else ->
            "Edited " +
                DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
                    .format(LocalDateTime.ofInstant(Instant.ofEpochMilli(modifiedAtMillis), ZoneId.systemDefault()))
    }
}

/** Card meta line under a document title (ENC-1277): type, size, edited time. */
fun libraryMetaLine(
    badgeLabel: String,
    sizeBytes: Long,
    modifiedAtMillis: Long,
    nowMillis: Long,
): String {
    val parts = mutableListOf(badgeLabel)
    if (sizeBytes > 0L) parts += formatBytes(sizeBytes)
    if (modifiedAtMillis > 0L) parts += formatRelativeEdited(modifiedAtMillis, nowMillis)
    return parts.joinToString(" \u00B7 ")
}

