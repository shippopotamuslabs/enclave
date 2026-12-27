package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolIconToken
import com.browntowndev.enclave.domain.model.inference.ToolTintToken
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

    /** Row label grammar (ENC-1197): running beats terminal; all-failed wins over performed. */
    fun waveLabel(calls: List<ToolCallRecord>): String {
        val count = calls.size
        val noun = if (count == 1) "tool call" else "tool calls"
        return when {
            calls.any { it.status == ToolCallStatus.RUNNING } -> "Running $count $noun"
            count > 0 && calls.all { it.status == ToolCallStatus.FAILED } ->
                "$count ${if (count == 1) "tool call" else "tool calls"} failed"
            else -> "Performed $count $noun"
        }
    }

    fun toCardUi(record: ToolCallRecord): ToolCallCardUi {
        val visual = ToolVisuals.forToolName(record.toolName)
        val detail =
            ToolCallDetailParser.parse(
                toolName = record.toolName,
                argumentsJson = record.argumentsJson,
                resultJson = record.resultJson,
                detailJson = record.detailJson,
            )
        val rows = detail.rows.map { ToolCallDetailRowUi(title = it.title, subtitle = it.subtitle) }
        val fields = detail.fields.map { ToolCallDetailFieldUi(label = fieldLabel(it.key), value = it.value) }.toMutableList()
        record.failureMessage?.takeIf { it.isNotBlank() }?.let { message ->
            fields += ToolCallDetailFieldUi(label = "Error", value = message)
        }
        val status = record.status.toUi()
        return ToolCallCardUi(
            callId = record.callId,
            toolName = record.toolName,
            title = visual.title,
            iconToken = visual.icon.toUi(),
            tintToken = visual.tint.toUi(),
            status = status,
            summary = record.summary?.takeIf { it.isNotBlank() } ?: visual.title,
            durationText = if (status == ToolCallStatusUi.RUNNING) null else formatToolDuration(record.durationMs),
            fields = fields.take(MAX_DETAIL_FIELDS),
            rows = rows,
            previewText = detail.previewText,
            failureMessage = record.failureMessage,
            argumentsJson = record.argumentsJson,
            argumentsTruncated = record.argumentsTruncated,
            resultJson = record.resultJson,
            resultTruncated = record.resultTruncated,
        )
    }

    private const val MS_PER_MINUTE = 60_000L
    private const val MS_PER_HOUR = 3_600_000L

    /** "0.4s" / "1.2s" / "1m 05s" (ENC-1197); null stays absent. */
    fun formatToolDuration(durationMs: Long?): String? {
        if (durationMs == null || durationMs < 0L) return null
        val totalSeconds = durationMs / 1000.0
        return when {
            durationMs < MS_PER_MINUTE -> formatSeconds(totalSeconds)
            durationMs < MS_PER_HOUR -> {
                val minutes = durationMs / MS_PER_MINUTE
                val seconds = (durationMs % MS_PER_MINUTE) / 1000L
                "${minutes}m ${seconds.toString().padStart(2, '0')}s"
            }
            else -> {
                val hours = durationMs / MS_PER_HOUR
                val minutes = (durationMs % MS_PER_HOUR) / MS_PER_MINUTE
                "${hours}h ${minutes.toString().padStart(2, '0')}m"
            }
        }
    }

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
        when (visual.icon) {
            ToolIconToken.SEARCH, ToolIconToken.IMAGE_SEARCH -> com.browntowndev.enclave.feature.chat.ToolCallBannerKind.SEARCH
            ToolIconToken.GLOBE -> com.browntowndev.enclave.feature.chat.ToolCallBannerKind.EXTRACT
            ToolIconToken.IMAGE, ToolIconToken.MOVIE, ToolIconToken.MUSIC_NOTE ->
                com.browntowndev.enclave.feature.chat.ToolCallBannerKind.MEDIA
            ToolIconToken.HISTORY -> com.browntowndev.enclave.feature.chat.ToolCallBannerKind.MEMORY
            ToolIconToken.DESCRIPTION -> com.browntowndev.enclave.feature.chat.ToolCallBannerKind.ARTIFACT
            ToolIconToken.ALTERNATE_EMAIL -> com.browntowndev.enclave.feature.chat.ToolCallBannerKind.X_SEARCH
            else -> com.browntowndev.enclave.feature.chat.ToolCallBannerKind.GENERIC
        }
    return com.browntowndev.enclave.feature.chat.ToolCallBannerUi(kind = kind, label = visual.title)
}
