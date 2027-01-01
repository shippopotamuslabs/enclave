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
import com.browntowndev.enclave.feature.chat.ToolCallStatusUi
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.components.messagebubble.UserBubble
import com.browntowndev.enclave.feature.chat.components.toolcalls.ToolCallStatusChip
import com.browntowndev.enclave.feature.chat.mapping.aggregateTurnActivity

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

    // ENC-1446: one activity collapsible per turn owns every thinking and
    // tool segment; it renders at the first activity segment's position and
    // the later activity segments do not render again. Text and steer
    // segments keep their in-place order around it.
    val activitySummary = remember(segments) { aggregateTurnActivity(segments) }
    val firstActivityOrdinal = activitySummary?.entries?.firstOrNull()?.ordinal
    segments.forEach { segment ->
        key(segment.ordinal) {
            when (segment) {
                is TranscriptSegmentUi.ThinkingBlock, is TranscriptSegmentUi.ToolCallsRow -> {
                    if (activitySummary != null && segment.ordinal == firstActivityOrdinal) {
                        TurnActivityCollapsible(
                            args =
                                TurnActivityCollapsibleArgs(
                                    summary = activitySummary,
                                    live = isStreaming || activitySummary.hasRunningActivity,
                                    isPreview = isPreview,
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
