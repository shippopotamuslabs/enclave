package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.feature.chat.ToolCallStatusUi
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi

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

/**
 * The run's active entry (ENC-1463): the last entry in turn order that is
 * still running — a streaming thought or a running tool wave. Null when
 * every entry has finished.
 */
internal fun activeTurnActivityEntry(summary: TurnActivitySummary): TurnActivityEntry? =
    summary.entries.lastOrNull { entry ->
        when (entry) {
            is TurnActivityEntry.Thought -> entry.isStreaming
            is TurnActivityEntry.Tools -> entry.wave.isRunning
        }
    }

/**
 * Live header for the active entry (ENC-1463): "Thinking 12s" while a
 * thought streams, "Calling 3 tools" while a tool wave runs. A finished
 * entry falls back to the bare "Thinking". A null entry with a positive
 * elapsed reads "Thinking 12s" too: the phase-live header (ENC-1483) has
 * no active entry during a chunkless reasoning gap and ticks from the
 * indicator start instead. A streaming entry at zero elapsed (ticker not
 * yet landed, ENC-1484) reads the bare "Thinking": the header never
 * shows a 0s count. The header only calls this for live runs.
 */
internal fun liveTurnActivityHeaderLabel(
    entry: TurnActivityEntry?,
    elapsedSeconds: Int,
): String {
    val tickLabel =
        if (elapsedSeconds > 0) {
            "Thinking ${formatTurnActivityDuration(elapsedSeconds.toLong())}"
        } else {
            "Thinking"
        }
    return when (entry) {
        is TurnActivityEntry.Thought ->
            if (entry.isStreaming) tickLabel else "Thinking"
        is TurnActivityEntry.Tools ->
            if (entry.wave.isRunning) {
                if (entry.wave.calls.size == 1) "Calling 1 tool" else "Calling ${entry.wave.calls.size} tools"
            } else {
                "Thinking"
            }
        null -> tickLabel
    }
}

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

/**
 * Sub-row label for a streaming thought entry (ENC-1484): live grammar
 * matching the header — "Thinking 12s" while the thought streams, bare
 * "Thinking" until the first tick lands. Finished entries keep
 * [thoughtEntryLabel]'s "Thought for".
 */
internal fun streamingThoughtEntryLabel(elapsedSeconds: Int): TurnActivityLabel =
    if (elapsedSeconds > 0) {
        TurnActivityLabel(
            lead = "Thinking",
            emphasis = formatTurnActivityDuration(elapsedSeconds.toLong()),
        )
    } else {
        TurnActivityLabel(lead = "Thinking", emphasis = "")
    }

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
