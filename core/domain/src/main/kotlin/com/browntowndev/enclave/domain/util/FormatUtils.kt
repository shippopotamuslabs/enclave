package com.browntowndev.enclave.domain.util

import java.util.Locale

fun formatBytes(bytes: Long): String =
    when {
        bytes < 1000 -> "$bytes B"
        bytes < 1000 * 1000 -> String.format(Locale.getDefault(), "%.1f KB", bytes / 1000.0)
        bytes < 1000 * 1000 * 1000 -> String.format(Locale.getDefault(), "%.1f MB", bytes / (1000.0 * 1000))
        else -> String.format(Locale.getDefault(), "%.2f GB", bytes / (1000.0 * 1000 * 1000))
    }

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

/**
 * Escapes a string for embedding inside a JSON string literal.
 *
 * Single home for the copies that lived in LocalToolResultPolicy and
 * ConversationErrorMapper, which escaped only backslash and quote and so
 * produced invalid JSON for values containing newlines, carriage returns,
 * tabs, or other control characters.
 */
fun escapeJson(value: String): String =
    buildString(value.length) {
        for (char in value) {
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else ->
                    if (char.code < 0x20) {
                        append(String.format(Locale.US, "\\u%04x", char.code))
                    } else {
                        append(char)
                    }
            }
        }
    }
