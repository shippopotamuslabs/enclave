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
 * Groups a turn's activity into runs: a run is a maximal sequence of
 * consecutive thinking/tool segments, broken by any non-blank answer or
 * user-steer segment. Blank answer segments render no text, so they stay
 * transparent and never split a run (ENC-1479). Each run aggregates
 * through [aggregateTurnActivity] on its own slice, so totals are per
 * run, and each summary's first entry ordinal is the anchor where that
 * run's collapsible renders in place.
 */
internal fun aggregateTurnActivityRuns(
    segments: List<TranscriptSegmentUi>,
): List<TurnActivitySummary> {
    val runs = mutableListOf<TurnActivitySummary>()
    val currentRun = mutableListOf<TranscriptSegmentUi>()
    fun flushRun() {
        if (currentRun.isNotEmpty()) {
            aggregateTurnActivity(currentRun)?.let { runs += it }
            currentRun.clear()
        }
    }
    for (segment in segments) {
        when (segment) {
            is TranscriptSegmentUi.ThinkingBlock, is TranscriptSegmentUi.ToolCallsRow ->
                currentRun += segment
            is TranscriptSegmentUi.AnswerBlock ->
                if (segment.text.isNotBlank()) flushRun()
            is TranscriptSegmentUi.UserSteer -> flushRun()
        }
    }
    flushRun()
    return runs
}

/**
 * True when the transcript ends at an activity run: the last activity
 * segment exists and no non-blank answer or user-steer segment follows it.
 * Blank answers stay transparent, matching [aggregateTurnActivityRuns]
 * (ENC-1483). Callers combine this with a Thinking indicator state to
 * render the last run's header live during a chunkless reasoning gap.
 */
internal fun endsWithActivityRun(segments: List<TranscriptSegmentUi>): Boolean {
    val lastActivityIndex =
        segments.indexOfLast { segment ->
            segment is TranscriptSegmentUi.ThinkingBlock || segment is TranscriptSegmentUi.ToolCallsRow
        }
    if (lastActivityIndex < 0) return false
    return segments.drop(lastActivityIndex + 1).none { segment ->
        segment is TranscriptSegmentUi.UserSteer ||
            (segment is TranscriptSegmentUi.AnswerBlock && segment.text.isNotBlank())
    }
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
