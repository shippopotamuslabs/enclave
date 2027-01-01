package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi

/**
 * One activity entry inside the per-turn collapsible (ENC-1446): a thinking
 * segment or one tool-call wave, kept in transcript order. The aggregation
 * below is the only owner of grouping and totals; segment renderers do not
 * decide their own placement.
 */
internal sealed interface TurnActivityEntry {
    val ordinal: Int

    data class Thought(
        override val ordinal: Int,
        val text: String,
        val durationSeconds: Long?,
        val thinkingStartTimeMs: Long?,
        val isStreaming: Boolean,
    ) : TurnActivityEntry

    data class Tools(
        override val ordinal: Int,
        val wave: TranscriptSegmentUi.ToolCallsRow,
        val filesTouched: Int,
    ) : TurnActivityEntry
}

/** Turn-wide activity totals for the collapsible header (ENC-1446). */
internal data class TurnActivitySummary(
    val entries: List<TurnActivityEntry>,
    val hasThought: Boolean,
    val totalThoughtSeconds: Long,
    val totalToolCalls: Int,
    val filesTouched: Int,
    val hasRunningActivity: Boolean,
)

/**
 * Aggregates every thinking segment and tool-call wave in one assistant
 * turn, in order (ENC-1446). Returns null when the turn has no activity, so
 * plain text turns render exactly as before.
 */
internal fun aggregateTurnActivity(
    segments: List<TranscriptSegmentUi>,
): TurnActivitySummary? {
    val entries = mutableListOf<TurnActivityEntry>()
    var totalThoughtSeconds = 0L
    var totalToolCalls = 0
    var filesTouched = 0
    val touchedPaths = mutableSetOf<String>()
    var hasRunningActivity = false

    for (segment in segments) {
        when (segment) {
            is TranscriptSegmentUi.ThinkingBlock -> {
                entries += TurnActivityEntry.Thought(
                    ordinal = segment.ordinal,
                    text = segment.text,
                    durationSeconds = segment.durationSeconds,
                    thinkingStartTimeMs = segment.thinkingStartTimeMs,
                    isStreaming = segment.isStreaming,
                )
                totalThoughtSeconds += (segment.durationSeconds ?: 0L).coerceAtLeast(0L)
                if (segment.isStreaming) hasRunningActivity = true
            }
            is TranscriptSegmentUi.ToolCallsRow -> {
                val paths = touchedFilePaths(segment)
                entries += TurnActivityEntry.Tools(
                    ordinal = segment.ordinal,
                    wave = segment,
                    filesTouched = paths.size,
                )
                totalToolCalls += segment.calls.size
                touchedPaths += paths
                if (segment.isRunning) hasRunningActivity = true
            }
            is TranscriptSegmentUi.AnswerBlock, is TranscriptSegmentUi.UserSteer -> Unit
        }
    }
    if (entries.isEmpty()) return null
    filesTouched = touchedPaths.size
    return TurnActivitySummary(
        entries = entries,
        hasThought = entries.any { it is TurnActivityEntry.Thought },
        totalThoughtSeconds = totalThoughtSeconds,
        totalToolCalls = totalToolCalls,
        filesTouched = filesTouched,
        hasRunningActivity = hasRunningActivity,
    )
}

/**
 * Finished collapsible header (ENC-1446): "Thought 10s, Called 7 tools".
 * Parts with no activity drop out; a thought total of zero seconds (no
 * recorded duration) reads as a bare "Thought".
 */
internal fun finishedTurnActivityHeaderLabel(summary: TurnActivitySummary): String {
    val parts = mutableListOf<String>()
    if (summary.hasThought) {
        parts += if (summary.totalThoughtSeconds > 0L) {
            "Thought ${formatTurnActivityDuration(summary.totalThoughtSeconds)}"
        } else {
            "Thought"
        }
    }
    if (summary.totalToolCalls > 0) {
        parts += calledToolsLabel(summary.totalToolCalls)
    }
    return parts.joinToString(", ")
}

/** "Called 5 tools" / "Called 1 tool" (ENC-1446 grammar). */
internal fun calledToolsLabel(count: Int): String =
    if (count == 1) "Called 1 tool" else "Called $count tools"

/** "6 files touched" / "1 file touched"; null when nothing was touched. */
internal fun filesTouchedLabel(count: Int): String? =
    when (count) {
        0 -> null
        1 -> "1 file touched"
        else -> "$count files touched"
    }

/**
 * One sub-row label (ENC-1446): [lead] and [detail] render muted, [emphasis]
 * renders bold primary — "Called **5 tools** 6 files touched",
 * "Thought for **10s**".
 */
internal data class TurnActivityLabel(
    val lead: String,
    val emphasis: String,
    val detail: String? = null,
    /** True for the running wave's "running..." detail, rendered in the warning accent. */
    val detailIsRunning: Boolean = false,
)

/** Sub-row label for a finished thought entry: "Thought for 10s". */
internal fun thoughtEntryLabel(entry: TurnActivityEntry.Thought): TurnActivityLabel =
    TurnActivityLabel(
        lead = "Thought for",
        emphasis = formatTurnActivityDuration((entry.durationSeconds ?: 0L).coerceAtLeast(0L)),
    )

/** Sub-row label for a streaming thought entry, using the live elapsed tick. */
internal fun streamingThoughtEntryLabel(elapsedSeconds: Int): TurnActivityLabel =
    TurnActivityLabel(
        lead = "Thought for",
        emphasis = formatTurnActivityDuration(elapsedSeconds.toLong().coerceAtLeast(0L)),
    )

/**
 * Sub-row label for a tool wave: "Called 5 tools", files detail when
 * touched. A running wave swaps the files detail for the running detail.
 */
internal fun toolsEntryLabel(entry: TurnActivityEntry.Tools): TurnActivityLabel =
    TurnActivityLabel(
        lead = "Called",
        emphasis = if (entry.wave.calls.size == 1) "1 tool" else "${entry.wave.calls.size} tools",
        detail = if (entry.wave.isRunning) "running..." else filesTouchedLabel(entry.filesTouched),
        detailIsRunning = entry.wave.isRunning,
    )

internal fun formatTurnActivityDuration(seconds: Long): String =
    when {
        seconds < 60L -> "${seconds}s"
        else -> "${seconds / 60}m ${seconds % 60}s"
    }

private val fileTouchingToolNames = setOf("write_file", "edit_file")

/**
 * Distinct workspace paths a wave touched: the `Path` field the domain
 * detail parser lifted from each file-writing tool's arguments (the stored
 * `file_path` alias surfaces as its own label). No JSON is parsed here; the
 * parser on the card owns the stored wire shape.
 */
private fun touchedFilePaths(wave: TranscriptSegmentUi.ToolCallsRow): Set<String> =
    wave.calls
        .filter { it.toolName in fileTouchingToolNames }
        .mapNotNull { call ->
            call.fields
                .firstOrNull { it.label == PATH_FIELD_LABEL || it.label == FILE_PATH_FIELD_LABEL }
                ?.value
                ?.takeIf { it.isNotBlank() }
        }.toSet()

private const val PATH_FIELD_LABEL = "Path"
private const val FILE_PATH_FIELD_LABEL = "File_path"
