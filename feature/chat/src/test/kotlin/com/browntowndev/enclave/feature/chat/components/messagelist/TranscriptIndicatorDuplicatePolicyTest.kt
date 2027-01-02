package com.browntowndev.enclave.feature.chat.components.messagelist

import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.ThinkingDataUi
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("Transcript duplicate-indicator suppression policy")
class TranscriptIndicatorDuplicatePolicyTest {
    @Test
    fun `top thinking strip hidden when transcript segments drive thinking UI`() {
        assertFalse(
            transcriptLayoutShowsTopThinkingIndicator(
                IndicatorState.Thinking(
                    thinkingRaw = "x",
                    thinkingDurationSeconds = 5L,
                    thinkingStartTime = 1L,
                ),
                suppressDuplicateThoughtForHeader = true,
            ),
        )
    }

    @Test
    fun `top thinking strip shown when no transcript duplicate suppression`() {
        assertTrue(
            transcriptLayoutShowsTopThinkingIndicator(
                IndicatorState.Thinking(
                    thinkingRaw = "x",
                    thinkingDurationSeconds = 5L,
                    thinkingStartTime = 1L,
                ),
                suppressDuplicateThoughtForHeader = false,
            ),
        )
    }

    @Test
    fun `aggregate thought header hidden for complete when suppression on`() {
        assertFalse(
            transcriptLayoutShowsAggregateThoughtForHeader(
                IndicatorState.Complete(
                    thinkingData = ThinkingDataUi(10L, "full trace", 0L),
                ),
                suppressDuplicateThoughtForHeader = true,
            ),
        )
    }

    @Test
    fun `aggregate thought header shown for complete when suppression off`() {
        assertTrue(
            transcriptLayoutShowsAggregateThoughtForHeader(
                IndicatorState.Complete(
                    thinkingData = ThinkingDataUi(10L, "full trace", 0L),
                ),
                suppressDuplicateThoughtForHeader = false,
            ),
        )
    }

    @Test
    fun `aggregate thought header hidden for generating when suppression on`() {
        assertFalse(
            transcriptLayoutShowsAggregateThoughtForHeader(
                IndicatorState.Generating(
                    thinkingData = ThinkingDataUi(3L, "partial", 0L),
                ),
                suppressDuplicateThoughtForHeader = true,
            ),
        )
    }

    @Test
    fun `aggregate header not shown when thinking raw blank`() {
        assertFalse(
            transcriptLayoutShowsAggregateThoughtForHeader(
                IndicatorState.Complete(
                    thinkingData = ThinkingDataUi(1L, "   ", 0L),
                ),
                suppressDuplicateThoughtForHeader = false,
            ),
        )
    }

    @Test
    fun `processing strip hidden when transcript segments exist`() {
        assertFalse(
            messageListShowsTopLevelStatusIndicator(
                indicatorState = IndicatorState.Processing,
                hasTranscriptSegments = true,
            ),
        )
    }

    @Test
    fun `processing strip shown when transcript empty`() {
        assertTrue(
            messageListShowsTopLevelStatusIndicator(
                indicatorState = IndicatorState.Processing,
                hasTranscriptSegments = false,
            ),
        )
    }

    // ENC-1483 matrix: a live collapsible header owns status (running
    // activity, or a phase-live last run in a chunkless gap); the trailing
    // strip shows only where no live header renders, so exactly one live
    // indicator row shows in every cell.
    @Test
    fun `trailing processing strip shown when idle with no running activity`() {
        assertTrue(
            transcriptLayoutShowsTrailingStatusIndicator(
                indicatorState = IndicatorState.Processing,
                hasRunningActivity = false,
                hasPhaseLiveHeader = false,
            ),
        )
    }

    @Test
    fun `trailing processing strip hidden when running tool wave owns status`() {
        assertFalse(
            transcriptLayoutShowsTrailingStatusIndicator(
                indicatorState = IndicatorState.Processing,
                hasRunningActivity = true,
                hasPhaseLiveHeader = false,
            ),
        )
    }

    @Test
    fun `trailing processing strip hidden when streaming thought owns status`() {
        assertFalse(
            transcriptLayoutShowsTrailingStatusIndicator(
                indicatorState = IndicatorState.Processing,
                hasRunningActivity = true,
                hasPhaseLiveHeader = false,
            ),
        )
    }

    @Test
    fun `trailing thinking strip shown in idle gap with no live header`() {
        assertTrue(
            transcriptLayoutShowsTrailingStatusIndicator(
                indicatorState =
                    IndicatorState.Thinking(
                        thinkingRaw = "next thought",
                        thinkingDurationSeconds = 0L,
                    ),
                hasRunningActivity = false,
                hasPhaseLiveHeader = false,
            ),
        )
    }

    @Test
    fun `trailing thinking strip hidden when single streaming thought owns status`() {
        assertFalse(
            transcriptLayoutShowsTrailingStatusIndicator(
                indicatorState =
                    IndicatorState.Thinking(
                        thinkingRaw = "streaming thought",
                        thinkingDurationSeconds = 0L,
                    ),
                hasRunningActivity = true,
                hasPhaseLiveHeader = false,
            ),
        )
    }

    @Test
    fun `trailing thinking strip hidden in finished wave then streaming thought cell`() {
        // Segment-present cell (ENC-1483): Think+Tools finished, then a
        // second thought streaming with no answer between. Aggregation
        // keeps one live run (see TurnActivityAggregationTest), so its
        // header owns status and the trailing strip must not duplicate it.
        assertFalse(
            transcriptLayoutShowsTrailingStatusIndicator(
                indicatorState =
                    IndicatorState.Thinking(
                        thinkingRaw = "second thought",
                        thinkingDurationSeconds = 19L,
                    ),
                hasRunningActivity = true,
                hasPhaseLiveHeader = false,
            ),
        )
    }

    @Test
    fun `trailing thinking strip hidden in device screenshot cell`() {
        // Device-real cell (ENC-1483): finished Think+Tools run, phase
        // Thinking, no streaming segment yet (chunkless reasoning gap).
        // The last run header renders phase-live, so it owns status.
        assertFalse(
            transcriptLayoutShowsTrailingStatusIndicator(
                indicatorState =
                    IndicatorState.Thinking(
                        thinkingRaw = "first thought",
                        thinkingDurationSeconds = 2L,
                    ),
                hasRunningActivity = false,
                hasPhaseLiveHeader = true,
            ),
        )
    }

    @Test
    fun `trailing thinking strip hidden when running tool wave owns status`() {
        assertFalse(
            transcriptLayoutShowsTrailingStatusIndicator(
                indicatorState =
                    IndicatorState.Thinking(
                        thinkingRaw = "thinking during tools",
                        thinkingDurationSeconds = 242L,
                    ),
                hasRunningActivity = true,
                hasPhaseLiveHeader = false,
            ),
        )
    }

    @Test
    fun `trailing status hidden for complete state`() {
        assertFalse(
            transcriptLayoutShowsTrailingStatusIndicator(
                indicatorState = IndicatorState.Complete(thinkingData = null),
                hasRunningActivity = false,
                hasPhaseLiveHeader = false,
            ),
        )
    }

    @Test
    fun `top thinking not shown for non thinking states`() {
        assertFalse(
            transcriptLayoutShowsTopThinkingIndicator(
                IndicatorState.Complete(thinkingData = null),
                suppressDuplicateThoughtForHeader = false,
            ),
        )
    }
}
