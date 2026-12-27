package com.browntowndev.enclave.feature.chat.components.assistantresponse

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.markdown.StreamableMarkdownText
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.components.messagebubble.UserBubble
import com.browntowndev.enclave.feature.chat.components.messagelist.ThoughtForHeader
import com.browntowndev.enclave.feature.chat.components.toolcalls.ToolCallPillChip
import com.browntowndev.enclave.feature.chat.components.toolcalls.ToolCallSummaryRow
import com.browntowndev.enclave.feature.chat.components.messagelist.formatThinkingDuration

// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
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

    segments.forEach { segment ->
        key(segment.ordinal) {
            TranscriptSegmentRow(
                segment = segment,
                isStreaming = isStreaming,
                isPreview = isPreview,
                onOpenToolCallsSheet = onOpenToolCallsSheet,
                onOpenThinkingSheet = onOpenThinkingSheet,
            )
        }
    }

    trailingStatusIndicator?.invoke()
}

@Composable
private fun TranscriptSegmentRow(
    segment: TranscriptSegmentUi,
    isStreaming: Boolean,
    isPreview: Boolean,
    onOpenToolCallsSheet: (TranscriptSegmentUi.ToolCallsRow) -> Unit,
    onOpenThinkingSheet: (
        text: String,
        durationSeconds: Long?,
        streaming: Boolean,
        elapsedForComplete: Int,
    ) -> Unit,
) {
    when (segment) {
        is TranscriptSegmentUi.ThinkingBlock -> {
            if (segment.isStreaming) {
                LiveThinkingTranscriptRow(
                    segment = segment,
                    isPreview = isPreview,
                ) {
                    onOpenThinkingSheet(
                        segment.text,
                        null,
                        true,
                        0,
                    )
                }
            } else {
                ThoughtForHeader(
                    durationText =
                        formatThinkingDuration(
                            (segment.durationSeconds ?: 0L).toInt().coerceAtLeast(0),
                        ),
                    isExpanded = false,
                ) {
                    onOpenThinkingSheet(
                        segment.text,
                        segment.durationSeconds,
                        false,
                        (segment.durationSeconds ?: 0L).toInt().coerceAtLeast(0),
                    )
                }
            }
        }
        is TranscriptSegmentUi.ToolCallsRow -> {
            ToolCallSummaryRow(row = segment, onOpenSheet = onOpenToolCallsSheet)
        }
        is TranscriptSegmentUi.AnswerBlock -> {
            AnswerBlockRow(segment = segment, isStreaming = isStreaming, isPreview = isPreview)
        }
        is TranscriptSegmentUi.UserSteer -> {
            // ENC-1210 (F5): the row owns this variant. The consumed steer
            // renders in place as the production user bubble, showing the
            // user's verbatim text (never the envelope marker).
            UserBubble(text = segment.verbatim)
        }
    }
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
            // ENC-1210: quiet marker for a steer-closed partial. Same tokens as the INTERRUPTED chip.
            Spacer(modifier = Modifier.height(4.dp))
            ToolCallPillChip(
                label = "Interrupted",
                containerColor = EnclaveThemeAccessor.colors.surfaceSunken,
                contentColor = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    }
}
