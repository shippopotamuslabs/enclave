package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.mapping.ChatTurnErrorAction
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorSurface
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorUi
import com.browntowndev.enclave.feature.chat.components.error.FailedTurnMessageStatus
import com.browntowndev.enclave.feature.chat.components.messagebubble.MessageBubble

/**
 * ENC-1467: a turn interrupted by process death is reconciled to a durable
 * FAILED row and renders the did-not-finish error state on reopen — blank
 * (bound to the user message) and partial (bound to the assistant row).
 */
@Composable
private fun DeadTurnStatesGallery() {
    val colors = EnclaveThemeAccessor.colors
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
                        content = ContentUi(text = "Write me a 5 paragraph essay about Frenchies."),
                        formattedTimestamp = "10:42 AM",
                    ),
                onEditClick = {},
            )
            FailedTurnMessageStatus(label = "Not sent", onRetry = {})
            ChatTurnErrorSurface(
                error =
                    ChatTurnErrorUi(
                        id = "dead-blank",
                        title = "The response didn't finish",
                        body = "Retry to send your message again.",
                        primaryAction = ChatTurnErrorAction.RETRY,
                    ),
                onAction = {},
                onDismiss = {},
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Frenchies are widely considered the best small dogs because of their temperament:",
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                color = colors.textPrimary,
            )
            FailedTurnMessageStatus(label = "Response stopped early", onRetry = {})
            ChatTurnErrorSurface(
                error =
                    ChatTurnErrorUi(
                        id = "dead-partial",
                        title = "The response didn't finish",
                        body = "Retry to send your message again. Your partial text stays above.",
                        primaryAction = ChatTurnErrorAction.RETRY,
                    ),
                onAction = {},
                onDismiss = {},
            )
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
