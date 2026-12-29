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
 * ENC-1266 goldens: the interrupted marker as its own named state. A
 * steer-closed assistant partial carries the quiet Interrupted chip under
 * the partial text, ahead of the consumed steer bubble. The sample state
 * comes from a production domain [Message] mapped through the production
 * transcript mapper (an answer block followed by a user steer maps to
 * interrupted), rendered by the production [AssistantResponseTranscript],
 * Light and Dark.
 */
@Composable
private fun SteerInterruptedSample() {
    val domainMessage =
        Message(
            id = MessageId("assistant-turn"),
            chatId = ChatId("chat-1"),
            content = Content(text = "Let me check the crates."),
            role = Role.ASSISTANT,
            messageState = MessageState.COMPLETE,
            transcriptSegments =
                listOf(
                    MessageTranscriptSegment.AssistantText(
                        ordinal = 0,
                        text = "Let me check the crates.",
                    ),
                    MessageTranscriptSegment.UserSteer(
                        ordinal = 1,
                        verbatim = "actually use rust",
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
@Preview(name = "Steer Interrupted Transcript Tonal Light", showBackground = true)
@Composable
fun SteerInterruptedTranscriptTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        SteerInterruptedSample()
    }
}

@PreviewTest
@Preview(name = "Steer Interrupted Transcript Tonal Dark", showBackground = true)
@Composable
fun SteerInterruptedTranscriptTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        SteerInterruptedSample()
    }
}
