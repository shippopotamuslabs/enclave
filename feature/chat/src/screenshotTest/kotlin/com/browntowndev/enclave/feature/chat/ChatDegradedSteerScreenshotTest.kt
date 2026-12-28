package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import com.browntowndev.enclave.feature.chat.components.messagebubble.MessageBubble
import com.browntowndev.enclave.feature.chat.mapping.ChatMessageUiMapper

/**
 * ENC-1210 goldens: a turn that settles with a pending steer keeps the
 * assistant partial as its own message, and the degraded plain user
 * message renders as the separate user bubble that starts the next turn.
 * Domain messages map through the production mapper and render through
 * the production transcript and bubble components, Light and Dark.
 */
@Composable
private fun DegradedSteerSample() {
    val mapper = ChatMessageUiMapper()
    val assistant =
        Message(
            id = MessageId("assistant-turn"),
            chatId = ChatId("chat-1"),
            content = Content(text = "Let me check the crates."),
            role = Role.ASSISTANT,
            messageState = MessageState.COMPLETE,
            createdAt = 1_700_000_100_000L,
            transcriptSegments =
                listOf(
                    MessageTranscriptSegment.AssistantText(
                        ordinal = 0,
                        text = "Let me check the crates.",
                    ),
                ),
        )
    val degradedUser =
        Message(
            id = MessageId("steer-1"),
            chatId = ChatId("chat-1"),
            content = Content(text = "actually use rust"),
            role = Role.USER,
            messageState = MessageState.COMPLETE,
            createdAt = 1_700_000_101_000L,
            updatedAt = 1_700_000_101_000L,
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
            message = mapper.map(assistant, emptyMap()),
            contentText = "",
            isStreaming = false,
            isPreview = true,
            trailingStatusIndicator = null,
            onOpenToolCallsSheet = {},
            onOpenThinkingSheet = { _, _, _, _ -> },
        )
        MessageBubble(message = mapper.map(degradedUser, emptyMap()))
    }
}

@PreviewTest
@Preview(name = "Degraded Steer Next Turn Tonal Light", showBackground = true)
@Composable
fun DegradedSteerNextTurnTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DegradedSteerSample()
    }
}

@PreviewTest
@Preview(name = "Degraded Steer Next Turn Tonal Dark", showBackground = true)
@Composable
fun DegradedSteerNextTurnTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DegradedSteerSample()
    }
}
