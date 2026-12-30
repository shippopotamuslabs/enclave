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
private val RichAssistantMarkdown =
    """
    Here is ~~rough~~ polished markdown with a [link](https://example.com) and inline math ${'$'}x^2 + y^2 = z^2${'$'}.

    > [!TIP] Handy tip
    > Use the spec colors.

    ```kotlin
    val answer = 42
    ```

    | Name | Value |
    |------|-------|
    | alpha | 1 |

    ${'$'}${'$'}
    \int_0^1 t^2 dt = \frac{1}{3}
    ${'$'}${'$'}
    """.trimIndent()

internal fun chatScreenSampleState(
    isReadOnly: Boolean,
    secondMessageText: String,
): ChatUiState =
    ChatUiState(
        messages =
            listOf(
                ChatMessage(
                    id = "1",
                    chatId = "1",
                    role = MessageRole.User,
                    content = ContentUi(text = "Hello!"),
                    formattedTimestamp = "10:30 AM",
                ),
                // Assistant rich-markdown row (ENC-1326): the mikepenz
                // immediate path renders in the preview harness.
                ChatMessage(
                    id = "2",
                    chatId = "1",
                    role = MessageRole.Assistant,
                    content = ContentUi(text = "$secondMessageText\n\n$RichAssistantMarkdown"),
                    formattedTimestamp = "10:31 AM",
                ),
            ),
        selectedModeModelName = "Gemma 4 E4B",
        isChatModelConfigured = true,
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
