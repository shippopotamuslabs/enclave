package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolIconToken
import com.browntowndev.enclave.domain.model.inference.ToolTintToken
import com.browntowndev.enclave.domain.model.inference.ToolCategory
import com.browntowndev.enclave.domain.model.inference.ToolVisuals
import com.browntowndev.enclave.domain.util.ToolCallDetailParser
import com.browntowndev.enclave.feature.chat.ToolCallCardUi
import com.browntowndev.enclave.feature.chat.ToolCallDetailFieldUi
import com.browntowndev.enclave.feature.chat.ToolCallDetailRowUi
import com.browntowndev.enclave.feature.chat.ToolCallStatusUi
import com.browntowndev.enclave.feature.chat.ToolIconUi
import com.browntowndev.enclave.feature.chat.ToolTintUi

/**
 * Maps captured tool-call records to transcript presentation (ENC-1197).
 *
 * The record owns what is shown: titles and icons come from
 * [ToolVisuals], the one-line summary and structured detail come from the
 * summarizer output stored on the record, and raw JSON stays verbatim for
 * the sheet's Raw toggle. Composables decide nothing about calls.
 */
object ToolCallUiMapper {
    private const val MAX_DETAIL_FIELDS = 8
    private const val MAX_FIELD_VALUE_CHARS = 600
    private const val PATH_FIELD_KEY = "path"
    private const val FILE_PATH_FIELD_KEY = "file_path"

    /**
     * Row label grammar (ENC-1197, golden review Dec 27): running beats
     * terminal; all-failed, all-cancelled, and all-interrupted name their
     * outcome; a mixed wave with stopped calls names the stopped part
     * instead of claiming every call performed; a mixed completed/failed
     * wave keeps "Performed" and surfaces its failures via
     * [waveFailedCount] on the row chip instead.
     */
    fun waveLabel(calls: List<ToolCallRecord>): String {
        val count = calls.size
        val noun = if (count == 1) "tool call" else "tool calls"
        val cancelled = calls.count { it.status == ToolCallStatus.CANCELLED }
        val interrupted = calls.count { it.status == ToolCallStatus.INTERRUPTED }
        return when {
            calls.any { it.status == ToolCallStatus.RUNNING } -> "Running $count $noun"
            count > 0 && calls.all { it.status == ToolCallStatus.FAILED } -> "$count $noun failed"
            count > 0 && cancelled == count -> "$count $noun cancelled"
            count > 0 && interrupted == count -> "$count $noun interrupted"
            cancelled + interrupted > 0 -> mixedStoppedLabel(calls, count, noun, cancelled, interrupted)
            else -> "Performed $count $noun"
        }
    }

    /** Failed-call count for the summary-row failure chip (ENC-1197 golden review); 0 means no chip. */
    fun waveFailedCount(calls: List<ToolCallRecord>): Int =
        calls.count { it.status == ToolCallStatus.FAILED }

    fun toCardUi(record: ToolCallRecord): ToolCallCardUi {
        val visual = ToolVisuals.forToolName(record.toolName)
        val detail =
            ToolCallDetailParser.parse(
                toolName = record.toolName,
                argumentsJson = record.argumentsJson,
                resultJson = record.resultJson,
                detailJson = record.detailJson,
            )
        val rows =
            detail.rows.map { row ->
                ToolCallDetailRowUi(
                    title = row.title,
                    subtitle = row.subtitle,
                    titleLabel = row.titleLabel?.let { fieldLabel(it) },
                    valueLabel = row.valueLabel?.let { fieldLabel(it) },
                )
            }
        val failureText = record.failureMessage?.takeIf { it.isNotBlank() }
        val fieldCap = if (failureText != null) MAX_DETAIL_FIELDS - 1 else MAX_DETAIL_FIELDS
        val fields =
            detail.fields.take(fieldCap)
                .map { ToolCallDetailFieldUi(label = fieldLabel(it.key), value = it.value) }
                .toMutableList()
        failureText?.let { message ->
            fields += ToolCallDetailFieldUi(label = "Error", value = message.boundedFieldValue())
        }
        val status = record.status.toUi()
        // ENC-1446: derive the touched path from the raw parser key (the
        // stored file_path alias surfaces as its own key) before label
        // formatting discards it; file-writing tools only.
        val touchedFilePath =
            if (record.toolName == ToolDefinition.WRITE_FILE.name ||
                record.toolName == ToolDefinition.EDIT_FILE.name
            ) {
                detail.fields
                    .firstOrNull { it.key == PATH_FIELD_KEY || it.key == FILE_PATH_FIELD_KEY }
                    ?.value
                    ?.takeIf { it.isNotBlank() }
            } else {
                null
            }
        return ToolCallCardUi(
            callId = record.callId,
            toolName = record.toolName,
            title = visual.title,
            iconToken = visual.icon.toUi(),
            tintToken = visual.tint.toUi(),
            status = status,
            summary = record.summary?.takeIf { it.isNotBlank() } ?: visual.title,
            durationText = if (status == ToolCallStatusUi.RUNNING) null else formatToolDuration(record.durationMs),
            durationMs = if (status == ToolCallStatusUi.RUNNING) null else record.durationMs,
            fields = fields,
            rows = rows,
            previewText = detail.previewText,
            argumentsJson = record.argumentsJson,
            argumentsTruncated = record.argumentsTruncated,
            resultJson = record.resultJson,
            resultTruncated = record.resultTruncated,
            touchedFilePath = touchedFilePath,
        )
    }

    private const val MS_PER_MINUTE = 60_000L
    private const val MS_PER_HOUR = 3_600_000L

    /** "0.4s" / "1.2s" / "1m 05s" (ENC-1197); null stays absent. */
    fun formatToolDuration(durationMs: Long?): String? {
        if (durationMs == null || durationMs < 0L) return null
        val totalSeconds = durationMs / 1000.0
        // Round to tenths first so 59_950ms promotes to "1m 00s", never "60.0s".
        val tenths = kotlin.math.round(totalSeconds * 10).toLong()
        val roundedMs = tenths * 100L
        return when {
            tenths < MS_PER_MINUTE / 100 -> formatSeconds(totalSeconds)
            roundedMs < MS_PER_HOUR -> {
                val minutes = roundedMs / MS_PER_MINUTE
                val seconds = (roundedMs % MS_PER_MINUTE) / 1000L
                "${minutes}m ${seconds.toString().padStart(2, '0')}s"
            }
            else -> {
                val hours = roundedMs / MS_PER_HOUR
                val minutes = (roundedMs % MS_PER_HOUR) / MS_PER_MINUTE
                "${hours}h ${minutes.toString().padStart(2, '0')}m"
            }
        }
    }

    private fun String.boundedFieldValue(): String =
        if (length <= MAX_FIELD_VALUE_CHARS) this else take(MAX_FIELD_VALUE_CHARS) + "…"

    private fun formatSeconds(totalSeconds: Double): String {
        val tenths = kotlin.math.round(totalSeconds * 10).toLong()
        val whole = tenths / 10
        val fraction = tenths % 10
        return if (fraction == 0L) "${whole}.0s" else "$whole.${fraction}s"
    }



    private fun fieldLabel(key: String): String {
        val spaced = buildString {
            key.forEachIndexed { index, char ->
                if (index > 0 && char.isUpperCase()) append(' ')
                append(char.lowercaseChar())
            }
        }
        return spaced.replaceFirstChar { it.uppercaseChar() }
    }

    private fun ToolCallStatus.toUi(): ToolCallStatusUi =
        when (this) {
            ToolCallStatus.RUNNING -> ToolCallStatusUi.RUNNING
            ToolCallStatus.COMPLETED -> ToolCallStatusUi.COMPLETED
            ToolCallStatus.FAILED -> ToolCallStatusUi.FAILED
            ToolCallStatus.CANCELLED -> ToolCallStatusUi.CANCELLED
            ToolCallStatus.INTERRUPTED -> ToolCallStatusUi.INTERRUPTED
        }

    private fun ToolIconToken.toUi(): ToolIconUi =
        when (this) {
            ToolIconToken.SEARCH -> ToolIconUi.SEARCH
            ToolIconToken.GLOBE -> ToolIconUi.GLOBE
            ToolIconToken.ALTERNATE_EMAIL -> ToolIconUi.ALTERNATE_EMAIL
            ToolIconToken.TERMINAL -> ToolIconUi.TERMINAL
            ToolIconToken.DESCRIPTION -> ToolIconUi.DESCRIPTION
            ToolIconToken.HISTORY -> ToolIconUi.HISTORY
            ToolIconToken.IMAGE -> ToolIconUi.IMAGE
            ToolIconToken.MOVIE -> ToolIconUi.MOVIE
            ToolIconToken.MUSIC_NOTE -> ToolIconUi.MUSIC_NOTE
            ToolIconToken.IMAGE_SEARCH -> ToolIconUi.IMAGE_SEARCH
            ToolIconToken.LINK -> ToolIconUi.LINK
            ToolIconToken.EXTENSION -> ToolIconUi.EXTENSION
            ToolIconToken.BUILD -> ToolIconUi.BUILD
        }

    private fun ToolTintToken.toUi(): ToolTintUi =
        when (this) {
            ToolTintToken.INDIGO -> ToolTintUi.INDIGO
            ToolTintToken.SKY -> ToolTintUi.SKY
            ToolTintToken.TEAL -> ToolTintUi.TEAL
            ToolTintToken.GREEN -> ToolTintUi.GREEN
            ToolTintToken.AMBER -> ToolTintUi.AMBER
            ToolTintToken.VIOLET -> ToolTintUi.VIOLET
            ToolTintToken.ROSE -> ToolTintUi.ROSE
            ToolTintToken.SLATE -> ToolTintUi.SLATE
        }
}

/** LiveVoice banner data derived from [ToolVisuals] (ENC-1197 retirement of the banner mapper maps). */
fun toolBannerUiFor(toolName: String): com.browntowndev.enclave.feature.chat.ToolCallBannerUi {
    val visual = ToolVisuals.forToolName(toolName)
    val kind =
        when (visual.category) {
            // WEB splits on the icon token (search vs extract); every other
            // category keys directly off the category ToolVisuals computed.
            ToolCategory.WEB ->
                if (visual.icon == ToolIconToken.GLOBE) {
                    com.browntowndev.enclave.feature.chat.ToolCallBannerKind.EXTRACT
                } else {
                    com.browntowndev.enclave.feature.chat.ToolCallBannerKind.SEARCH
                }
            ToolCategory.X, ToolCategory.X_COMPANION -> com.browntowndev.enclave.feature.chat.ToolCallBannerKind.X_SEARCH
            ToolCategory.MEMORY -> com.browntowndev.enclave.feature.chat.ToolCallBannerKind.MEMORY
            ToolCategory.MEDIA -> com.browntowndev.enclave.feature.chat.ToolCallBannerKind.MEDIA
            ToolCategory.VISION -> com.browntowndev.enclave.feature.chat.ToolCallBannerKind.IMAGE
            else -> com.browntowndev.enclave.feature.chat.ToolCallBannerKind.GENERIC
        }
    return com.browntowndev.enclave.feature.chat.ToolCallBannerUi(kind = kind, label = visual.title)
}

private fun mixedStoppedLabel(
    calls: List<ToolCallRecord>,
    count: Int,
    noun: String,
    cancelled: Int,
    interrupted: Int,
): String {
    val performed = calls.count { it.status == ToolCallStatus.COMPLETED }
    val head = if (performed > 0) "Performed $performed of $count $noun" else "$count $noun"
    val stopped = buildList {
        if (cancelled > 0) add("$cancelled cancelled")
        if (interrupted > 0) add("$interrupted interrupted")
    }
    return head + ", " + stopped.joinToString(", ")
}
