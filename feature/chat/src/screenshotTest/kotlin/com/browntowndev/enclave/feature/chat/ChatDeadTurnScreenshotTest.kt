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
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.feature.chat.components.assistantresponse.AssistantResponse
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorSurface
import com.browntowndev.enclave.feature.chat.components.error.FailedTurnMessageStatus
import com.browntowndev.enclave.feature.chat.components.messagebubble.MessageBubble

/**
 * ENC-1467: a turn interrupted by process death is reconciled to a durable
 * FAILED row and renders the did-not-finish error state on reopen — blank
 * (bound to the user message) and partial (bound to the assistant row).
 * Copy and labels come from the production notice mapper.
 */
@Composable
private fun DeadTurnStatesGallery() {
    val colors = EnclaveThemeAccessor.colors
    val userText = "Write me a 5 paragraph essay about Frenchies."
    val blankRow =
        ChatNoticeMapper
            .noticeFor(
                id = 1,
                kind = ChatInferenceFailureKind.INTERRUPTED,
                retryText = userText,
                context = ChatNoticeContext(targetMessageId = "u-1"),
            ).toRowUi()
    val partialRow =
        ChatNoticeMapper
            .noticeFor(
                id = 2,
                kind = ChatInferenceFailureKind.INTERRUPTED,
                retryText = userText,
                context = ChatNoticeContext(targetMessageId = "a-1", isPartialStream = true),
            ).toRowUi()
    Column(
        modifier =
            Modifier
                .width(390.dp)
                .background(colors.surfaceBase)
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MessageBubble(
                message =
                    ChatMessage(
                        id = "u-1",
                        chatId = "c-1",
                        role = MessageRole.User,
                        content = ContentUi(text = userText),
                        formattedTimestamp = "10:42 AM",
                    ),
                onEditClick = {},
            )
            FailedTurnMessageStatus(label = blankRow.statusLabel, onRetry = {})
            ChatTurnErrorSurface(error = blankRow.error, onAction = {}, onDismiss = {})
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistantResponse(
                message =
                    ChatMessage(
                        id = "a-1",
                        chatId = "c-1",
                        role = MessageRole.Assistant,
                        content =
                            ContentUi(
                                text =
                                    "Frenchies are widely considered the best small dogs " +
                                        "because of their temperament:",
                            ),
                        formattedTimestamp = "10:43 AM",
                        indicatorState = IndicatorState.Complete(thinkingData = null),
                    ),
            )
            FailedTurnMessageStatus(label = partialRow.statusLabel, onRetry = {})
            ChatTurnErrorSurface(error = partialRow.error, onAction = {}, onDismiss = {})
        }
    }
}

@PreviewTest
@Preview(name = "ChatDeadTurn States Light", showBackground = true, heightDp = 900)
@Composable
fun ChatDeadTurnStatesLightScreenshot() {
    EnclaveTheme(darkTheme = false) {
        DeadTurnStatesGallery()
    }
}

@PreviewTest
@Preview(name = "ChatDeadTurn States Dark", showBackground = true, heightDp = 900)
@Composable
fun ChatDeadTurnStatesDarkScreenshot() {
    EnclaveTheme(darkTheme = true) {
        DeadTurnStatesGallery()
    }
}
