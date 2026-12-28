package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.feature.chat.components.assistantresponse.AssistantResponseTranscript
import com.browntowndev.enclave.feature.chat.mapping.mapTranscriptSegmentsToUi

/**
 * ENC-1210 goldens: a consumed mid-turn steer renders in place inside the
 * assistant transcript as a user bubble with the verbatim text, Light and
 * Dark. The sample state comes from a production domain [Message] mapped
 * through the production transcript mapper, rendered by the production
 * [AssistantResponseTranscript].
 */
@Composable
private fun SteerSegmentSample() {
    val domainMessage =
        Message(
            id = MessageId("assistant-turn"),
            chatId = ChatId("chat-1"),
            content = Content(text = "Let me check the crates.Switched to the Rust engine."),
            role = Role.ASSISTANT,
            messageState = MessageState.COMPLETE,
            transcriptSegments =
                listOf(
                    MessageTranscriptSegment.Thinking(
                        ordinal = 0,
                        text = "Plan the answer.",
                        thinkingDurationSeconds = 2L,
                    ),
                    MessageTranscriptSegment.AssistantText(
                        ordinal = 1,
                        text = "Let me check the crates.",
                    ),
                    MessageTranscriptSegment.UserSteer(
                        ordinal = 2,
                        verbatim = "actually use rust",
                    ),
                    MessageTranscriptSegment.AssistantText(
                        ordinal = 3,
                        text = "Switched to the Rust engine.",
                    ),
                ),
        )
    val message =
        ChatMessage(
            id = domainMessage.id.value,
            chatId = "chat-1",
            role = MessageRole.Assistant,
            content = ContentUi(text = ""),
            formattedTimestamp = "10:31 AM",
            transcriptSegments = mapTranscriptSegmentsToUi(domainMessage),
        )
    Column(
        modifier =
            Modifier
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .padding(16.dp)
                .width(360.dp),
    ) {
        AssistantResponseTranscript(
            message = message,
            contentText = "",
            isStreaming = false,
            isPreview = true,
            trailingStatusIndicator = null,
            onOpenToolCallsSheet = {},
            onOpenThinkingSheet = { _, _, _, _ -> },
        )
    }
}

@PreviewTest
@Preview(name = "Steer Segment Transcript Tonal Light", showBackground = true)
@Composable
fun SteerSegmentTranscriptTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        SteerSegmentSample()
    }
}

@PreviewTest
@Preview(name = "Steer Segment Transcript Tonal Dark", showBackground = true)
@Composable
fun SteerSegmentTranscriptTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        SteerSegmentSample()
    }
}
