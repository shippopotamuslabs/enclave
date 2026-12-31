package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.browntowndev.enclave.feature.chat.components.InputBar
import com.browntowndev.enclave.feature.chat.components.QueuedSteerBubble
import com.browntowndev.enclave.feature.chat.components.assistantresponse.AssistantResponseTranscript
import com.browntowndev.enclave.feature.chat.mapping.mapTranscriptSegmentsToUi

/**
 * ENC-1355 goldens: queued steer bubbles at the bottom of the chat in FIFO
 * order, a delivered steer transitioned in place to the standard consumed
 * segment, and the composer edit state with the second bubble held. Samples
 * render production composables; transcript state comes from a production
 * domain [Message] mapped through the production transcript mapper.
 */
private const val QUEUED_STEER_ONE = "Stop — use the coding environment for this, not the document builder"
private const val QUEUED_STEER_TWO = "Use the python-documents-data environment"
private const val QUEUED_STEER_THREE = "Also check the contrast on the input bar"

private fun queuedSampleMessage(segments: List<MessageTranscriptSegment>): ChatMessage {
    val domainMessage =
        Message(
            id = MessageId("assistant-turn"),
            chatId = ChatId("chat-1"),
            content = Content(text = ""),
            role = Role.ASSISTANT,
            messageState = MessageState.COMPLETE,
            transcriptSegments = segments,
        )
    return ChatMessage(
        id = domainMessage.id.value,
        chatId = "chat-1",
        role = MessageRole.Assistant,
        content = ContentUi(text = ""),
        formattedTimestamp = "10:31 AM",
        transcriptSegments = mapTranscriptSegmentsToUi(domainMessage),
    )
}

@Composable
private fun QueuedStreamingTranscript(message: ChatMessage) {
    AssistantResponseTranscript(
        message = message,
        contentText = "",
        isStreaming = true,
        isPreview = true,
        trailingStatusIndicator = null,
        onOpenToolCallsSheet = {},
        onOpenThinkingSheet = { _, _, _, _ -> },
    )
}

@Composable
private fun QueuedSingleSample() {
    val message =
        queuedSampleMessage(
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
            ),
        )
    Column(
        modifier =
            Modifier
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .padding(16.dp)
                .width(360.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        QueuedStreamingTranscript(message)
        QueuedSteerBubble(text = QUEUED_STEER_ONE, position = 1, isEditing = false, onClick = {})
    }
}

@Composable
private fun QueuedMultipleSample() {
    val message =
        queuedSampleMessage(
            listOf(
                MessageTranscriptSegment.AssistantText(
                    ordinal = 0,
                    text = "Let me check the crates.",
                ),
            ),
        )
    Column(
        modifier =
            Modifier
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .padding(16.dp)
                .width(360.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        QueuedStreamingTranscript(message)
        QueuedSteerBubble(text = QUEUED_STEER_ONE, position = 1, isEditing = false, onClick = {})
        QueuedSteerBubble(text = QUEUED_STEER_TWO, position = 2, isEditing = false, onClick = {})
        QueuedSteerBubble(text = QUEUED_STEER_THREE, position = 3, isEditing = false, onClick = {})
    }
}

@Composable
private fun QueuedDeliveredSample() {
    val message =
        queuedSampleMessage(
            listOf(
                MessageTranscriptSegment.AssistantText(
                    ordinal = 0,
                    text = "Let me check the crates.",
                ),
                MessageTranscriptSegment.UserSteer(
                    ordinal = 1,
                    verbatim = QUEUED_STEER_ONE,
                ),
                MessageTranscriptSegment.AssistantText(
                    ordinal = 2,
                    text = "Got it — switching to the coding environment.",
                ),
            ),
        )
    Column(
        modifier =
            Modifier
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .padding(16.dp)
                .width(360.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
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
        QueuedSteerBubble(text = QUEUED_STEER_TWO, position = 1, isEditing = false, onClick = {})
    }
}

@Composable
private fun QueuedEditComposerSample() {
    Column(
        modifier =
            Modifier
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .width(360.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            QueuedSteerBubble(text = QUEUED_STEER_ONE, position = 1, isEditing = false, onClick = {})
            QueuedSteerBubble(text = QUEUED_STEER_TWO, position = 2, isEditing = true, onClick = {})
            QueuedSteerBubble(text = QUEUED_STEER_THREE, position = 3, isEditing = false, onClick = {})
        }
        InputBar(
            modifier = Modifier.fillMaxWidth(),
            inputText = "",
            speechState = ChatSpeechStateUi.Idle,
            selectedImageUris = emptyList(),
            selectedFileName = null,
            isPhotoAttachmentEnabled = true,
            photoAttachmentMaxItems = 1,
            photoAttachmentDisabledReason = null,
            isGenerating = true,
            canStop = true,
            isGlobalInferenceBlocked = false,
            isLiveVoiceEnabled = true,
            onInputChange = {},
            onSend = {},
            onStopGenerating = {},
            onImageAttach = {},
            onFileAttach = {},
            onClearImage = {},
            onClearFile = {},
            onMicClick = {},
            onLiveVoiceClick = {},
            steerEdit = SteerEditUi(steerId = "steer-2", draft = QUEUED_STEER_TWO),
            steerEditPosition = 2,
            steerEditTotal = 3,
        )
    }
}

@PreviewTest
@Preview(name = "Queued Steer Single Tonal Light", showBackground = true)
@Composable
fun QueuedSteerSingleTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        QueuedSingleSample()
    }
}

@PreviewTest
@Preview(name = "Queued Steer Single Tonal Dark", showBackground = true)
@Composable
fun QueuedSteerSingleTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        QueuedSingleSample()
    }
}

@PreviewTest
@Preview(name = "Queued Steer Multiple Tonal Light", showBackground = true)
@Composable
fun QueuedSteerMultipleTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        QueuedMultipleSample()
    }
}

@PreviewTest
@Preview(name = "Queued Steer Multiple Tonal Dark", showBackground = true)
@Composable
fun QueuedSteerMultipleTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        QueuedMultipleSample()
    }
}

@PreviewTest
@Preview(name = "Queued Steer Delivered Tonal Light", showBackground = true)
@Composable
fun QueuedSteerDeliveredTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        QueuedDeliveredSample()
    }
}

@PreviewTest
@Preview(name = "Queued Steer Delivered Tonal Dark", showBackground = true)
@Composable
fun QueuedSteerDeliveredTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        QueuedDeliveredSample()
    }
}

@PreviewTest
@Preview(name = "Queued Steer Edit Composer Tonal Light", showBackground = true)
@Composable
fun QueuedSteerEditComposerTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        QueuedEditComposerSample()
    }
}

@PreviewTest
@Preview(name = "Queued Steer Edit Composer Tonal Dark", showBackground = true)
@Composable
fun QueuedSteerEditComposerTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        QueuedEditComposerSample()
    }
}
