package com.browntowndev.enclave.feature.chat.mapping

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import com.browntowndev.enclave.feature.chat.ToolCallCardUi
import com.browntowndev.enclave.feature.chat.ToolCallStatusUi
import com.browntowndev.enclave.feature.chat.ToolIconUi
import com.browntowndev.enclave.feature.chat.ToolTintUi
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi

class TurnActivityAggregationTest {
    // Mirrors the mapper gate (ENC-1446): only the file-writing tools carry
    // a structured touched path, whatever arguments the call started with.
    private fun card(
        callId: String,
        toolName: String = "web_search",
        status: ToolCallStatusUi = ToolCallStatusUi.COMPLETED,
        path: String? = null,
    ) = ToolCallCardUi(
        callId = callId,
        toolName = toolName,
        title = toolName,
        iconToken = ToolIconUi.BUILD,
        tintToken = ToolTintUi.SLATE,
        status = status,
        summary = toolName,
        touchedFilePath =
            if (toolName == "write_file" || toolName == "edit_file") path else null,
    )

    private fun wave(
        ordinal: Int,
        vararg calls: ToolCallCardUi,
    ) = TranscriptSegmentUi.ToolCallsRow(
        ordinal = ordinal,
        label = "wave $ordinal",
        isRunning = calls.any { it.status == ToolCallStatusUi.RUNNING },
        calls = calls.toList(),
        failedCount = calls.count { it.status == ToolCallStatusUi.FAILED },
    )

    private fun thought(
        ordinal: Int,
        durationSeconds: Long? = null,
        isStreaming: Boolean = false,
    ) = TranscriptSegmentUi.ThinkingBlock(
        ordinal = ordinal,
        text = "thinking $ordinal",
        durationSeconds = durationSeconds,
        isStreaming = isStreaming,
    )

    private fun answer(
        ordinal: Int,
        text: String = "answer $ordinal",
    ) = TranscriptSegmentUi.AnswerBlock(ordinal = ordinal, text = text)

    @Test
    fun interleaved_segments_aggregate_in_turn_order_with_summed_totals() {
        val summary =
            aggregateTurnActivity(
                listOf(
                    thought(ordinal = 0, durationSeconds = 4L),
                    wave(ordinal = 1, card("a"), card("b"), card("c")),
                    answer(ordinal = 2),
                    thought(ordinal = 3, durationSeconds = 6L),
                    wave(ordinal = 4, card("d"), card("e")),
                    answer(ordinal = 5),
                ),
            )!!

        assertEquals(listOf(0, 1, 3, 4), summary.entries.map { it.ordinal })
        assertTrue(summary.entries[0] is TurnActivityEntry.Thought)
        assertTrue(summary.entries[1] is TurnActivityEntry.Tools)
        assertEquals(10L, summary.totalThoughtSeconds)
        assertEquals(5, summary.totalToolCalls)
        assertTrue(summary.hasThought)
        assertEquals("Thought 10s, Called 5 tools", finishedTurnActivityHeaderLabel(summary))
    }

    @Test
    fun thinking_only_turn_has_no_tool_totals() {
        val summary =
            aggregateTurnActivity(
                listOf(thought(ordinal = 0, durationSeconds = 12L), answer(ordinal = 1)),
            )!!

        assertEquals(1, summary.entries.size)
        assertEquals(0, summary.totalToolCalls)
        assertEquals("Thought 12s", finishedTurnActivityHeaderLabel(summary))
    }

    @Test
    fun tools_only_turn_has_no_thought_total() {
        val summary =
            aggregateTurnActivity(
                listOf(wave(ordinal = 0, card("a"), card("b")), answer(ordinal = 1)),
            )!!

        assertTrue(!summary.hasThought)
        assertEquals("Called 2 tools", finishedTurnActivityHeaderLabel(summary))
    }

    @Test
    fun turn_without_activity_returns_null() {
        assertNull(aggregateTurnActivity(listOf(answer(ordinal = 0))))
        assertNull(aggregateTurnActivity(emptyList()))
    }

    @Test
    fun running_wave_marks_live_activity_and_running_sub_row() {
        val summary =
            aggregateTurnActivity(
                listOf(
                    wave(ordinal = 0, card("a"), card("b", status = ToolCallStatusUi.RUNNING)),
                ),
            )!!

        assertTrue(summary.hasRunningActivity)
        val entry = summary.entries.single() as TurnActivityEntry.Tools
        val label = toolsEntryLabel(entry)
        assertEquals("Called", label.lead)
        assertEquals("2 tools", label.emphasis)
        assertEquals("running...", label.detail)
        assertTrue(label.detailIsRunning)
    }

    @Test
    fun streaming_thought_marks_live_activity() {
        val summary =
            aggregateTurnActivity(listOf(thought(ordinal = 0, isStreaming = true)))!!

        assertTrue(summary.hasRunningActivity)
        val entry = summary.entries.single() as TurnActivityEntry.Thought
        assertTrue(entry.isStreaming)
    }

    @Test
    fun files_touched_counts_distinct_paths_per_wave_and_turn() {
        val summary =
            aggregateTurnActivity(
                listOf(
                    wave(
                        ordinal = 0,
                        card("a", toolName = "write_file", path = "src/A.kt"),
                        card("b", toolName = "edit_file", path = "src/B.kt"),
                        card("c", toolName = "write_file", path = "src/A.kt"),
                        card("d", toolName = "read_file", path = "src/C.kt"),
                    ),
                    wave(
                        ordinal = 1,
                        card("e", toolName = "edit_file", path = "src/D.kt"),
                    ),
                ),
            )!!

        val firstWave = summary.entries[0] as TurnActivityEntry.Tools
        assertEquals(2, firstWave.filesTouched)
        assertEquals("2 files touched", toolsEntryLabel(firstWave).detail)
        assertEquals(3, summary.filesTouched)
        assertEquals("3 files touched", filesTouchedLabel(summary.filesTouched))
    }

    @Test
    fun singular_grammar_for_one_tool_and_one_file() {
        val summary =
            aggregateTurnActivity(
                listOf(
                    wave(
                        ordinal = 0,
                        card("a", toolName = "write_file", path = "src/A.kt"),
                    ),
                ),
            )!!

        assertEquals("Called 1 tool", finishedTurnActivityHeaderLabel(summary))
        assertEquals("1 file touched", filesTouchedLabel(summary.filesTouched))
        val label = toolsEntryLabel(summary.entries.single() as TurnActivityEntry.Tools)
        assertEquals("1 tool", label.emphasis)
    }

    @Test
    fun thought_without_recorded_duration_reads_bare_in_header_and_sub_row() {
        val summary = aggregateTurnActivity(listOf(thought(ordinal = 0)))!!

        assertEquals("Thought", finishedTurnActivityHeaderLabel(summary))
        val label = thoughtEntryLabel(summary.entries.single() as TurnActivityEntry.Thought)
        assertEquals("Thought", label.lead)
        assertEquals("", label.emphasis)
    }

    @Test
    fun thought_with_recorded_zero_duration_keeps_thought_for_in_sub_row() {
        val summary =
            aggregateTurnActivity(listOf(thought(ordinal = 0, durationSeconds = 0L)))!!

        assertEquals("Thought", finishedTurnActivityHeaderLabel(summary))
        val label = thoughtEntryLabel(summary.entries.single() as TurnActivityEntry.Thought)
        assertEquals("Thought for", label.lead)
        assertEquals("0s", label.emphasis)
    }

    @Test
    fun failed_write_and_edit_cards_touch_no_files() {
        val summary =
            aggregateTurnActivity(
                listOf(
                    wave(
                        ordinal = 0,
                        card("a", toolName = "write_file", status = ToolCallStatusUi.FAILED, path = "src/A.kt"),
                        card("b", toolName = "edit_file", status = ToolCallStatusUi.FAILED, path = "src/B.kt"),
                    ),
                ),
            )!!

        val entry = summary.entries.single() as TurnActivityEntry.Tools
        assertEquals(0, entry.filesTouched)
        assertEquals(0, summary.filesTouched)
        assertEquals("2 failed", toolsEntryLabel(entry).detail)
        assertTrue(toolsEntryLabel(entry).detailIsError)
    }

    @Test
    fun cancelled_and_interrupted_write_cards_touch_no_files() {
        val summary =
            aggregateTurnActivity(
                listOf(
                    wave(
                        ordinal = 0,
                        card("a", toolName = "write_file", status = ToolCallStatusUi.CANCELLED, path = "src/A.kt"),
                        card("b", toolName = "edit_file", status = ToolCallStatusUi.INTERRUPTED, path = "src/B.kt"),
                    ),
                ),
            )!!

        val entry = summary.entries.single() as TurnActivityEntry.Tools
        assertEquals(0, entry.filesTouched)
        assertEquals(0, summary.filesTouched)
        assertEquals("1 cancelled, 1 interrupted", toolsEntryLabel(entry).detail)
        assertTrue(!toolsEntryLabel(entry).detailIsError)
    }

    @Test
    fun mixed_wave_counts_only_completed_paths() {
        val summary =
            aggregateTurnActivity(
                listOf(
                    wave(
                        ordinal = 0,
                        card("a", toolName = "write_file", path = "src/A.kt"),
                        card("b", toolName = "write_file", status = ToolCallStatusUi.FAILED, path = "src/B.kt"),
                        card("c", toolName = "edit_file", status = ToolCallStatusUi.CANCELLED, path = "src/C.kt"),
                        card("d", toolName = "edit_file", path = "src/A.kt"),
                    ),
                ),
            )!!

        val entry = summary.entries.single() as TurnActivityEntry.Tools
        assertEquals(1, entry.filesTouched)
        assertEquals(1, summary.filesTouched)
        assertEquals("1 failed, 1 cancelled, 1 file touched", toolsEntryLabel(entry).detail)
        assertTrue(toolsEntryLabel(entry).detailIsError)
    }

    @Test
    fun tools_label_surfaces_outcome_detail_for_failed_and_cancelled_waves() {
        val failedSummary =
            aggregateTurnActivity(
                listOf(
                    wave(
                        ordinal = 0,
                        card("a", status = ToolCallStatusUi.FAILED),
                        card("b", status = ToolCallStatusUi.FAILED),
                        card("c"),
                    ),
                ),
            )!!
        val failedLabel = toolsEntryLabel(failedSummary.entries.single() as TurnActivityEntry.Tools)
        assertEquals("2 failed", failedLabel.detail)
        assertTrue(failedLabel.detailIsError)
        assertTrue(!failedLabel.detailIsRunning)

        val cancelledSummary =
            aggregateTurnActivity(
                listOf(
                    wave(
                        ordinal = 0,
                        card("a", status = ToolCallStatusUi.CANCELLED),
                        card("b"),
                    ),
                ),
            )!!
        val cancelledLabel =
            toolsEntryLabel(cancelledSummary.entries.single() as TurnActivityEntry.Tools)
        assertEquals("1 cancelled", cancelledLabel.detail)
        assertTrue(!cancelledLabel.detailIsError)
    }

    // ENC-1463: the live header names the active entry, not a static
    // "Thinking", and the active entry is the last still-running one.
    @Test
    fun live_header_for_streaming_thought_shows_elapsed() {
        val summary = aggregateTurnActivity(listOf(thought(ordinal = 0, isStreaming = true)))!!
        val entry = activeTurnActivityEntry(summary)

        // ENC-1484: zero elapsed (ticker not yet landed) reads bare, never "0s".
        assertEquals("Thinking", liveTurnActivityHeaderLabel(entry, elapsedSeconds = 0))
        assertEquals("Thinking 1m 5s", liveTurnActivityHeaderLabel(entry, elapsedSeconds = 65))
    }

    @Test
    fun live_header_for_running_wave_shows_calling_count() {
        val oneCall =
            aggregateTurnActivity(
                listOf(wave(ordinal = 0, card("a", status = ToolCallStatusUi.RUNNING))),
            )!!
        assertEquals(
            "Calling 1 tool",
            liveTurnActivityHeaderLabel(activeTurnActivityEntry(oneCall), elapsedSeconds = 0),
        )

        val threeCalls =
            aggregateTurnActivity(
                listOf(
                    wave(
                        ordinal = 0,
                        card("a", status = ToolCallStatusUi.RUNNING),
                        card("b"),
                        card("c"),
                    ),
                ),
            )!!
        assertEquals(
            "Calling 3 tools",
            liveTurnActivityHeaderLabel(activeTurnActivityEntry(threeCalls), elapsedSeconds = 0),
        )
    }

    // ENC-1484 Bug 1: a streaming thought sub-row uses live grammar; a
    // finished thought sub-row keeps "Thought for".
    @Test
    fun streaming_thought_sub_row_uses_live_grammar_finished_keeps_thought_for() {
        val streaming = streamingThoughtEntryLabel(elapsedSeconds = 12)
        assertEquals("Thinking", streaming.lead)
        assertEquals("12s", streaming.emphasis)

        val atZero = streamingThoughtEntryLabel(elapsedSeconds = 0)
        assertEquals("Thinking", atZero.lead)
        assertEquals("", atZero.emphasis)

        val finishedSummary =
            aggregateTurnActivity(listOf(thought(ordinal = 0, durationSeconds = 12L)))!!
        val finished = thoughtEntryLabel(finishedSummary.entries.single() as TurnActivityEntry.Thought)
        assertEquals("Thought for", finished.lead)
        assertEquals("12s", finished.emphasis)
    }

    // ENC-1484 Bug 2 transition cells: sealed thought, wave not yet
    // running — no active entry, so the phase-live label carries the
    // indicator elapsed; at zero it stays bare and never prints "0s".
    // Sealed thought with a running wave reads "Calling …" at any elapsed.
    @Test
    fun thought_to_tool_transition_cells_never_show_zero_elapsed() {
        val sealedPlusPendingWave =
            aggregateTurnActivity(
                listOf(
                    thought(ordinal = 0, durationSeconds = 10L),
                    wave(ordinal = 1, card("a"), card("b")),
                ),
            )!!
        val pendingEntry = activeTurnActivityEntry(sealedPlusPendingWave)
        assertNull(pendingEntry)
        assertEquals("Thinking", liveTurnActivityHeaderLabel(pendingEntry, elapsedSeconds = 0))
        assertEquals("Thinking 10s", liveTurnActivityHeaderLabel(pendingEntry, elapsedSeconds = 10))

        val sealedPlusRunningWave =
            aggregateTurnActivity(
                listOf(
                    thought(ordinal = 0, durationSeconds = 10L),
                    wave(
                        ordinal = 1,
                        card("a", status = ToolCallStatusUi.RUNNING),
                        card("b", status = ToolCallStatusUi.RUNNING),
                    ),
                ),
            )!!
        val runningEntry = activeTurnActivityEntry(sealedPlusRunningWave)
        assertTrue(runningEntry is TurnActivityEntry.Tools)
        assertEquals("Calling 2 tools", liveTurnActivityHeaderLabel(runningEntry, elapsedSeconds = 0))
        assertEquals("Calling 2 tools", liveTurnActivityHeaderLabel(runningEntry, elapsedSeconds = 10))
    }

    @Test
    fun live_header_falls_back_to_thinking_for_finished_or_missing_entry() {
        val finished = aggregateTurnActivity(listOf(thought(ordinal = 0, durationSeconds = 3L)))!!

        assertEquals(
            "Thinking",
            liveTurnActivityHeaderLabel(finished.entries.single(), elapsedSeconds = 9),
        )
        // ENC-1483 phase-live header: no active entry in a chunkless gap,
        // so a positive indicator elapsed still ticks in the label.
        assertEquals("Thinking 9s", liveTurnActivityHeaderLabel(null, elapsedSeconds = 9))
        assertEquals("Thinking", liveTurnActivityHeaderLabel(null, elapsedSeconds = 0))
    }

    @Test
    fun active_entry_is_last_running_entry_in_turn_order() {
        val finishedThoughtThenRunningTools =
            aggregateTurnActivity(
                listOf(
                    thought(ordinal = 0, durationSeconds = 4L),
                    wave(
                        ordinal = 1,
                        card("a", status = ToolCallStatusUi.RUNNING),
                        card("b", status = ToolCallStatusUi.RUNNING),
                    ),
                ),
            )!!
        val toolsEntry = activeTurnActivityEntry(finishedThoughtThenRunningTools)
        assertTrue(toolsEntry is TurnActivityEntry.Tools)
        assertEquals(1, toolsEntry?.ordinal)

        val finishedToolsThenStreamingThought =
            aggregateTurnActivity(
                listOf(
                    wave(ordinal = 0, card("a"), card("b")),
                    thought(ordinal = 1, isStreaming = true),
                ),
            )!!
        val thoughtEntry = activeTurnActivityEntry(finishedToolsThenStreamingThought)
        assertTrue(thoughtEntry is TurnActivityEntry.Thought)
        assertEquals(1, thoughtEntry?.ordinal)
    }

    @Test
    fun active_entry_is_null_when_every_entry_finished() {
        val summary =
            aggregateTurnActivity(
                listOf(
                    thought(ordinal = 0, durationSeconds = 4L),
                    wave(ordinal = 1, card("a"), card("b")),
                ),
            )!!

        assertNull(activeTurnActivityEntry(summary))
    }

    private fun steer(ordinal: Int) =
        TranscriptSegmentUi.UserSteer(ordinal = ordinal, verbatim = "steer $ordinal")

    @Test
    fun runs_split_on_every_answer_with_anchor_ordinals() {
        val runs =
            aggregateTurnActivityRuns(
                listOf(
                    thought(ordinal = 0, durationSeconds = 4L),
                    answer(ordinal = 1),
                    wave(ordinal = 2, card("a"), card("b")),
                    answer(ordinal = 3),
                    thought(ordinal = 4, durationSeconds = 6L),
                ),
            )

        assertEquals(3, runs.size)
        assertEquals(listOf(0, 2, 4), runs.map { it.entries.first().ordinal })
    }

    @Test
    fun consecutive_thought_and_tools_form_one_run() {
        val runs =
            aggregateTurnActivityRuns(
                listOf(
                    thought(ordinal = 0, durationSeconds = 4L),
                    wave(ordinal = 1, card("a"), card("b"), card("c")),
                    answer(ordinal = 2),
                ),
            )

        assertEquals(1, runs.size)
        assertEquals(listOf(0, 1), runs.single().entries.map { it.ordinal })
        assertEquals(3, runs.single().totalToolCalls)
    }

    @Test
    fun answers_only_turn_has_no_runs() {
        assertEquals(
            emptyList<TurnActivitySummary>(),
            aggregateTurnActivityRuns(listOf(answer(ordinal = 0), answer(ordinal = 1))),
        )
        assertEquals(emptyList<TurnActivitySummary>(), aggregateTurnActivityRuns(emptyList()))
    }

    @Test
    fun blank_answer_does_not_break_run() {
        val runs =
            aggregateTurnActivityRuns(
                listOf(
                    thought(ordinal = 0, durationSeconds = 4L),
                    answer(ordinal = 1, text = ""),
                    wave(ordinal = 2, card("a")),
                    answer(ordinal = 3, text = "   "),
                    thought(ordinal = 4, durationSeconds = 6L),
                ),
            )

        assertEquals(1, runs.size)
        assertEquals(listOf(0, 2, 4), runs.single().entries.map { it.ordinal })
    }

    // ENC-1483 screenshot cell: a missing answer segment (no AnswerBlock at
    // all between the wave and the next thought) is transparent like a blank
    // one, so the streaming thought extends the same live run instead of
    // starting a second finished/live pair.
    @Test
    fun missing_answer_between_wave_and_streaming_thought_keeps_one_live_run() {
        val runs =
            aggregateTurnActivityRuns(
                listOf(
                    thought(ordinal = 0, durationSeconds = 2L),
                    wave(ordinal = 1, card("a"), card("b")),
                    thought(ordinal = 2, isStreaming = true),
                ),
            )

        assertEquals(1, runs.size)
        assertEquals(listOf(0, 1, 2), runs.single().entries.map { it.ordinal })
        assertTrue(runs.single().hasRunningActivity)
        val active = activeTurnActivityEntry(runs.single())
        assertTrue(active is TurnActivityEntry.Thought)
        assertEquals(2, active?.ordinal)
    }

    // ENC-1483: the phase-live predicate looks only at what follows the
    // last activity segment. Blank answers stay transparent.
    @Test
    fun ends_with_activity_run_true_only_at_transcript_end() {
        assertTrue(
            endsWithActivityRun(
                listOf(
                    thought(ordinal = 0, durationSeconds = 2L),
                    wave(ordinal = 1, card("a"), card("b")),
                ),
            ),
        )
        assertTrue(
            endsWithActivityRun(
                listOf(
                    thought(ordinal = 0, durationSeconds = 2L),
                    wave(ordinal = 1, card("a")),
                    answer(ordinal = 2, text = "   "),
                ),
            ),
        )
        assertTrue(!endsWithActivityRun(listOf(thought(ordinal = 0), answer(ordinal = 1))))
        assertTrue(!endsWithActivityRun(listOf(thought(ordinal = 0), steer(ordinal = 1))))
        assertTrue(!endsWithActivityRun(listOf(answer(ordinal = 0))))
        assertTrue(!endsWithActivityRun(emptyList()))
    }

    @Test
    fun user_steer_breaks_runs() {
        val runs =
            aggregateTurnActivityRuns(
                listOf(
                    thought(ordinal = 0, durationSeconds = 4L),
                    steer(ordinal = 1),
                    wave(ordinal = 2, card("a")),
                ),
            )

        assertEquals(2, runs.size)
        assertEquals(listOf(0, 2), runs.map { it.entries.first().ordinal })
    }

    @Test
    fun run_totals_are_per_run_not_per_turn() {
        val runs =
            aggregateTurnActivityRuns(
                listOf(
                    thought(ordinal = 0, durationSeconds = 4L),
                    wave(ordinal = 1, card("a"), card("b")),
                    answer(ordinal = 2),
                    thought(ordinal = 3, durationSeconds = 6L),
                    wave(ordinal = 4, card("c")),
                ),
            )

        assertEquals(2, runs.size)
        assertEquals(4L, runs[0].totalThoughtSeconds)
        assertEquals(2, runs[0].totalToolCalls)
        assertEquals("Thought 4s, Called 2 tools", finishedTurnActivityHeaderLabel(runs[0]))
        assertEquals(6L, runs[1].totalThoughtSeconds)
        assertEquals(1, runs[1].totalToolCalls)
        assertEquals("Thought 6s, Called 1 tool", finishedTurnActivityHeaderLabel(runs[1]))
    }

    @Test
    fun missing_or_blank_path_never_counts_as_touched_file() {
        val summary =
            aggregateTurnActivity(
                listOf(
                    wave(
                        ordinal = 0,
                        card("a", toolName = "write_file"),
                        card("b", toolName = "write_file", path = "  "),
                    ),
                ),
            )!!

        assertEquals(0, summary.filesTouched)
        assertNull(filesTouchedLabel(summary.filesTouched))
    }
}
