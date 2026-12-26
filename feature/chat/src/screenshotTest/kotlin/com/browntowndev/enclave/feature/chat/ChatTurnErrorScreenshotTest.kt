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
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorAction
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorSurface
import com.browntowndev.enclave.feature.chat.components.error.ChatTurnErrorUi
import com.browntowndev.enclave.feature.chat.components.error.FailedTurnMessageStatus
import com.browntowndev.enclave.feature.chat.components.messagebubble.MessageBubble

/** ENC-1113 light and dark goldens for the single inline turn error surface. */
@Composable
private fun ErrorSurfaceStatesGallery() {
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
                        content = ContentUi(text = "Summarize the Q4 notes."),
                        formattedTimestamp = "10:42 AM",
                    ),
                onEditClick = {},
            )
            FailedTurnMessageStatus(label = "Not sent", onRetry = {})
            ChatTurnErrorSurface(
                error =
                    ChatTurnErrorUi(
                        id = "err-cred",
                        title = "Can't access this provider's key",
                        body = "Add or update this key in Settings to use cloud chat.",
                        primaryAction = ChatTurnErrorAction.OPEN_SETTINGS,
                    ),
                onAction = {},
                onDismiss = {},
            )
        }

        ChatTurnErrorSurface(
            error =
                ChatTurnErrorUi(
                    id = "err-provider",
                    title = "This model is unavailable",
                    body = "The provider couldn't respond right now. Pick another model to continue.",
                    primaryAction = ChatTurnErrorAction.PICK_ANOTHER_MODEL,
                ),
            onAction = {},
            onDismiss = {},
        )

        ChatTurnErrorSurface(
            error =
                ChatTurnErrorUi(
                    id = "err-offline",
                    title = "Couldn't reach the model",
                    body = "Check your connection, then retry.",
                    primaryAction = ChatTurnErrorAction.RETRY,
                ),
            onAction = {},
            onDismiss = {},
        )

        ChatTurnErrorSurface(
            error =
                ChatTurnErrorUi(
                    id = "err-allowance",
                    title = "Monthly cloud limit reached",
                    body = "Upgrade your plan in Settings, or wait for your limit to reset.",
                    primaryAction = ChatTurnErrorAction.UPGRADE,
                ),
            onAction = {},
            onDismiss = {},
        )

        ChatTurnErrorSurface(
            error =
                ChatTurnErrorUi(
                    id = "err-unknown",
                    title = "Something went wrong",
                    body = "Retry your message. If it keeps happening, share the reference below.",
                    primaryAction = ChatTurnErrorAction.RETRY,
                    correlationId = "A7F3-92C1",
                ),
            onAction = {},
            onDismiss = {},
        )

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Here are the first two takeaways from the Q4 review:",
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                color = colors.textPrimary,
            )
            FailedTurnMessageStatus(label = "Response stopped early", onRetry = {})
            ChatTurnErrorSurface(
                error =
                    ChatTurnErrorUi(
                        id = "err-partial",
                        title = "The response didn't finish",
                        body = "Retry to send your message again. Your partial text stays above.",
                        primaryAction = ChatTurnErrorAction.RETRY,
                        isPartialStream = true,
                    ),
                onAction = {},
                onDismiss = {},
            )
        }
    }
}

@PreviewTest
@Preview(name = "ChatTurnErrorSurface States Light", showBackground = true, heightDp = 1120)
@Composable
fun ChatTurnErrorSurfaceStatesLightScreenshot() {
    EnclaveTheme(darkTheme = false) {
        ErrorSurfaceStatesGallery()
    }
}

@PreviewTest
@Preview(name = "ChatTurnErrorSurface States Dark", showBackground = true, heightDp = 1120)
@Composable
fun ChatTurnErrorSurfaceStatesDarkScreenshot() {
    EnclaveTheme(darkTheme = true) {
        ErrorSurfaceStatesGallery()
    }
}
