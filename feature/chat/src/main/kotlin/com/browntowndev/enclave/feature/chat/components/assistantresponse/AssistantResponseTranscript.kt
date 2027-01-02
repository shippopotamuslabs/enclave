package com.browntowndev.enclave.feature.chat.components.assistantresponse

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.markdown.StreamableMarkdownText
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.ToolCallStatusUi
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.components.messagebubble.UserBubble
import com.browntowndev.enclave.feature.chat.components.toolcalls.ToolCallStatusChip
import com.browntowndev.enclave.feature.chat.mapping.aggregateTurnActivityRuns
import com.browntowndev.enclave.feature.chat.mapping.endsWithActivityRun

// ENC-1437 (LongParameterList, kept): screenshot/preview callers pass contentText/isStreaming overrides that derivation from message would change; the 7-param surface is the test-visible contract.
@Suppress("LongParameterList")
@Composable
internal fun AssistantResponseTranscript(
    message: ChatMessage,
    contentText: String,
    isStreaming: Boolean,
    isPreview: Boolean,
    trailingStatusIndicator: @Composable (() -> Unit)?,
    onOpenToolCallsSheet: (TranscriptSegmentUi.ToolCallsRow) -> Unit,
    onOpenThinkingSheet: (
        text: String,
        durationSeconds: Long?,
        streaming: Boolean,
        elapsedForComplete: Int,
    ) -> Unit,
) {
    val segments = message.transcriptSegments
    if (segments.isEmpty()) {
        StreamableMarkdownText(
            markdown = contentText,
            modifier = Modifier.fillMaxWidth(),
            enableScroll = false,
            isStreaming = isStreaming,
            isPreview = isPreview,
            bodyStyle = AssistantResponseBodyTextStyle,
        )
        return
    }

    // One activity collapsible per run (a maximal run of consecutive
    // thinking/tool segments, broken by answer and steer segments): each
    // run's collapsible renders in place at its first segment's position
    // and the later activity segments of that run do not render again.
    // Text and steer segments keep their in-place order around them.
    val runs = remember(segments) { aggregateTurnActivityRuns(segments) }
    val runByAnchorOrdinal = runs.associateBy { it.entries.first().ordinal }
    val lastRunAnchorOrdinal = runs.lastOrNull()?.entries?.firstOrNull()?.ordinal
    // Phase-live last run (ENC-1483): turn phase is Thinking and the
    // transcript ends at this run, but no thought segment streams yet
    // (chunkless reasoning gap after a wave). The header renders live and
    // ticks from the indicator start; the trailing strip hides.
    val thinkingIndicator = message.indicatorState as? IndicatorState.Thinking
    val thinkingStartMs: Long? = thinkingIndicator?.thinkingStartTime
    val phaseLiveAtEnd = (thinkingIndicator != null) && endsWithActivityRun(segments)
    segments.forEach { segment ->
        key(segment.ordinal) {
            when (segment) {
                is TranscriptSegmentUi.ThinkingBlock, is TranscriptSegmentUi.ToolCallsRow -> {
                    runByAnchorOrdinal[segment.ordinal]?.let { runSummary ->
                        val phaseLive =
                            phaseLiveAtEnd && !runSummary.hasRunningActivity &&
                                segment.ordinal == lastRunAnchorOrdinal
                        TurnActivityCollapsible(
                            args =
                                TurnActivityCollapsibleArgs(
                                    summary = runSummary,
                                    // Per-run live (ENC-1463): only this run's own
                                    // streaming thought or running wave counts.
                                    // Message-level isStreaming would mark every
                                    // finished run in a streaming turn as live.
                                    // Phase-live (ENC-1483) extends only the last
                                    // run, only at the transcript end.
                                    live = runSummary.hasRunningActivity || phaseLive,
                                    liveThinkingStartTimeMs = if (phaseLive) thinkingStartMs else null,
                                    isPreview = isPreview,
                                    // Message-scoped state key (ENC-1481): the
                                    // message id plus this run's anchor ordinal,
                                    // so slot reuse across messages cannot leak
                                    // one run's expanded state into another.
                                    expandedStateKey = "${message.id}:${segment.ordinal}",
                                    onOpenToolCallsSheet = onOpenToolCallsSheet,
                                    onOpenThinkingSheet = onOpenThinkingSheet,
                                ),
                        )
                    }
                }
                is TranscriptSegmentUi.AnswerBlock ->
                    AnswerBlockRow(segment = segment, isStreaming = isStreaming, isPreview = isPreview)
                is TranscriptSegmentUi.UserSteer -> {
                    // ENC-1210 (F5): the row owns this variant. The consumed steer
                    // renders in place as the production user bubble, showing the
                    // user's verbatim text (never the envelope marker).
                    UserBubble(text = segment.verbatim)
                }
            }
        }
    }

    trailingStatusIndicator?.invoke()
}

@Composable
private fun AnswerBlockRow(
    segment: TranscriptSegmentUi.AnswerBlock,
    isStreaming: Boolean,
    isPreview: Boolean,
) {
    Column {
        StreamableMarkdownText(
            markdown = segment.text,
            modifier = Modifier.fillMaxWidth(),
            enableScroll = false,
            isStreaming = segment.isStreaming && isStreaming,
            isPreview = isPreview,
            bodyStyle = AssistantResponseBodyTextStyle,
        )
        if (segment.interrupted) {
            // ENC-1210: quiet marker for a steer-closed partial, owned by the INTERRUPTED chip.
            Spacer(modifier = Modifier.height(4.dp))
            ToolCallStatusChip(status = ToolCallStatusUi.INTERRUPTED)
        }
    }
}
