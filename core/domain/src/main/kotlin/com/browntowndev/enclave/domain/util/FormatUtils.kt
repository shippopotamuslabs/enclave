package com.browntowndev.enclave.domain.util

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun formatBytes(bytes: Long): String =
    when {
        bytes < 1000 -> "$bytes B"
        bytes < 1000 * 1000 -> String.format(Locale.US, "%.1f KB", bytes / 1000.0)
        bytes < 1000 * 1000 * 1000 -> String.format(Locale.US, "%.1f MB", bytes / (1000.0 * 1000))
        else -> String.format(Locale.US, "%.2f GB", bytes / (1000.0 * 1000 * 1000))
    }

/** Formats a downloaded/total byte pair, e.g. "5.2 MB / 10.5 MB". */
fun formatBytesPair(
    downloadedBytes: Long,
    totalBytes: Long,
): String = "${formatBytes(downloadedBytes)} / ${formatBytes(totalBytes)}"

private const val TIME_OF_DAY_PATTERN = "h:mm a"

/**
 * Formats a time of day as "h:mm a" in the default locale, e.g. "1:07 PM"
 * (ENC-791). Single home for the copies that lived in the history list
 * mapper and the chat message mapper; the formatter is built per call so
 * the locale is read at use time, as the per-call copies did.
 */
fun formatTimeOfDay(dateTime: LocalDateTime): String =
    DateTimeFormatter.ofPattern(TIME_OF_DAY_PATTERN, Locale.getDefault()).format(dateTime)

/** Epoch-millis overload of [formatTimeOfDay], rendered in the system zone. */
fun formatTimeOfDay(epochMilli: Long): String =
    formatTimeOfDay(
        LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMilli), ZoneId.systemDefault()),
    )

/** Formats a download speed in MB/s, e.g. "1.5 MB/s". */
fun formatDownloadSpeed(speedMBps: Double): String = String.format(Locale.US, "%.1f MB/s", speedMBps)

/**
 * Formats an ETA in seconds for download progress.
 *
 * Single home for the copies that lived in DownloadSpeedTracker (which
 * rendered fractional hours unformatted, e.g. "1.0169444444444444 hours")
 * and WorkProgressParser (which formatted them as "%.1f hours"). The
 * WorkProgressParser rendering wins; the negative sentinel keeps
 * DownloadSpeedTracker's "Calculating..." behavior.
 */
fun formatEta(seconds: Long): String =
    when {
        seconds < 0 -> "Calculating..."
        seconds < 60 -> "< 1 min"
        seconds < 3600 -> "${seconds / 60} min"
        else -> String.format(Locale.US, "%.1f hours", seconds / 3600.0)
    }
