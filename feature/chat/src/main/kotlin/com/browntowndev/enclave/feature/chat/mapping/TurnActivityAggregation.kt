package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.feature.chat.ToolCallStatusUi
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
    /** True when the detail carries failures, rendered in the error accent (ENC-1446). */
    val detailIsError: Boolean = false,
)

/**
 * Sub-row label for a finished thought entry: "Thought for 10s". A thought
 * with no recorded duration renders as a bare "Thought" with an empty
 * emphasis (ENC-1446); a recorded duration, even zero, keeps "Thought for".
 */
internal fun thoughtEntryLabel(entry: TurnActivityEntry.Thought): TurnActivityLabel {
    val durationSeconds = entry.durationSeconds
    return if (durationSeconds == null) {
        TurnActivityLabel(lead = "Thought", emphasis = "")
    } else {
        TurnActivityLabel(
            lead = "Thought for",
            emphasis = formatTurnActivityDuration(durationSeconds.coerceAtLeast(0L)),
        )
    }
}

/** Sub-row label for a streaming thought entry, using the live elapsed tick. */
internal fun streamingThoughtEntryLabel(elapsedSeconds: Int): TurnActivityLabel =
    TurnActivityLabel(
        lead = "Thought for",
        emphasis = formatTurnActivityDuration(elapsedSeconds.toLong().coerceAtLeast(0L)),
    )

/**
 * Sub-row label for a tool wave: "Called 5 tools", files detail when
 * touched. A running wave swaps the files detail for the running detail.
 * A finished wave surfaces its outcome in the detail (ENC-1446): failures
 * first, then cancelled and interrupted counts, then files touched — so a
 * failed or stopped wave never reads as a plain successful call.
 */
internal fun toolsEntryLabel(entry: TurnActivityEntry.Tools): TurnActivityLabel {
    val wave = entry.wave
    val emphasis = if (wave.calls.size == 1) "1 tool" else "${wave.calls.size} tools"
    if (wave.isRunning) {
        return TurnActivityLabel(
            lead = "Called",
            emphasis = emphasis,
            detail = "running...",
            detailIsRunning = true,
        )
    }
    val detailParts = waveOutcomeParts(wave) + listOfNotNull(filesTouchedLabel(entry.filesTouched))
    return TurnActivityLabel(
        lead = "Called",
        emphasis = emphasis,
        detail = detailParts.joinToString(", ").takeIf { it.isNotEmpty() },
        detailIsError = wave.failedCount > 0,
    )
}

/** Finished-wave outcome parts ("2 failed", "1 cancelled") in failed, cancelled, interrupted order (ENC-1446). */
private fun waveOutcomeParts(wave: TranscriptSegmentUi.ToolCallsRow): List<String> =
    listOf(
        wave.failedCount to "failed",
        wave.calls.count { it.status == ToolCallStatusUi.CANCELLED } to "cancelled",
        wave.calls.count { it.status == ToolCallStatusUi.INTERRUPTED } to "interrupted",
    ).mapNotNull { (count, noun) -> if (count > 0) "$count $noun" else null }

internal fun formatTurnActivityDuration(seconds: Long): String =
    when {
        seconds < 60L -> "${seconds}s"
        else -> "${seconds / 60}m ${seconds % 60}s"
    }

/**
 * Distinct workspace paths a wave touched (ENC-1446): the structured
 * `touchedFilePath` the mapper derives from the raw parser field, counted
 * only for completed calls — a failed, cancelled, or interrupted write
 * never touched its file.
 */
private fun touchedFilePaths(wave: TranscriptSegmentUi.ToolCallsRow): Set<String> =
    wave.calls
        .filter { it.status == ToolCallStatusUi.COMPLETED }
        .mapNotNull { it.touchedFilePath?.takeIf { path -> path.isNotBlank() } }
        .toSet()
