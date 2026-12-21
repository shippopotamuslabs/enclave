package com.browntowndev.enclave.domain.util

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Fixed-decimal formatting (ENC-921): single home for the `Double.format`
 * and inline `"%.Nf".format(...)` copies.
 *
 * Semantics are exactly `Formatter` `%f` (the pre-consolidation copies):
 * HALF_UP rounding, no thousands grouping, `NaN`/`Infinity` rendered by the
 * formatter. The `locale` parameter preserves the copies' genuine
 * divergence rather than silently unifying it: default-locale copies (the
 * deleted settings `Double.format`, OpenRouter metrics, BYOK tuning
 * values, live-voice mic level) omit it and read the default locale at
 * call time; `Locale.US` copies (this file's byte/speed/ETA rendering and
 * chat telemetry) pass `Locale.US` explicitly.
 *
 * The DecimalFormat USD-pricing copy deliberately does not use this
 * helper: it groups thousands, allows 0-4 variable fraction digits, and
 * rounds HALF_EVEN. It stays presentation-only in
 * `ApiModelPricingFormat` (ENC-781).
 */
fun Double.formatFixed(
    digits: Int,
    locale: Locale = Locale.getDefault(Locale.Category.FORMAT),
): String = String.format(locale, "%.${digits}f", this)

/**
 * [Double.formatFixed] overload for the Float-valued copies (BYOK tuning,
 * mic level). Passes the Float itself to the formatter (as the original
 * `String.format("%.Nf", float)` call sites did) rather than widening to
 * Double first.
 */
fun Float.formatFixed(
    digits: Int,
    locale: Locale = Locale.getDefault(Locale.Category.FORMAT),
): String = String.format(locale, "%.${digits}f", this)

fun formatBytes(bytes: Long): String =
    when {
        bytes < 1000 -> "$bytes B"
        bytes < 1000 * 1000 -> "${(bytes / 1000.0).formatFixed(1, Locale.US)} KB"
        bytes < 1000 * 1000 * 1000 -> "${(bytes / (1000.0 * 1000)).formatFixed(1, Locale.US)} MB"
        else -> "${(bytes / (1000.0 * 1000 * 1000)).formatFixed(2, Locale.US)} GB"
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
fun formatDownloadSpeed(speedMBps: Double): String = "${speedMBps.formatFixed(1, Locale.US)} MB/s"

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
        else -> "${(seconds / 3600.0).formatFixed(1, Locale.US)} hours"
    }
