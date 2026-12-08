package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId

/**
 * Shared ChatScreen sample for the hosted-chat and shared-chat screenshot
 * scenes. One parameterized sample keeps the wide callback wiring in a
 * single place; callers vary only [isReadOnly], the second message text,
 * and [ChatScreenSample]'s `useHost` branch.
 */
internal fun chatScreenSampleState(
    isReadOnly: Boolean,
    secondMessageText: String,
): ChatUiState =
    ChatUiState(
        messages =
            listOf(
                ChatMessage(
                    id = MessageId("1"),
                    chatId = ChatId("1"),
                    role = MessageRole.User,
                    content = ContentUi(text = "Hello!"),
                    formattedTimestamp = "10:30 AM",
                ),
                // User rows only: the full assistant markdown path renders
                // blank in the preview harness (verified on first record).
                ChatMessage(
                    id = MessageId("2"),
                    chatId = ChatId("1"),
                    role = MessageRole.User,
                    content = ContentUi(text = secondMessageText),
                    formattedTimestamp = "10:31 AM",
                ),
            ),
        selectedModeModelName = "Gemma 4 E4B",
        isReadOnly = isReadOnly,
    )

@Composable
internal fun ChatScreenSample(
    uiState: ChatUiState,
    useHost: Boolean,
) {
    val content: @Composable () -> Unit = {
        Box(modifier = Modifier.width(360.dp).height(640.dp)) {
            ChatScreen(
                uiState = uiState,
                onNavigateToHistory = {},
                onNewChat = {},
                onSendMessage = {},
                onStopGenerating = {},
                onModeChange = {},
                onInputChange = {},
                onEditMessage = {},
                onPlayAudio = {},
                onPauseAudio = {},
                onImagesSelected = {},
                onRemoveImage = {},
                onFileSelected = {},
                onClearFile = {},
                onShieldTap = {},
                onMicClick = {},
            )
        }
    }
    if (useHost) {
        EnclaveGlassHost(content = content)
    } else {
        content()
    }
}
