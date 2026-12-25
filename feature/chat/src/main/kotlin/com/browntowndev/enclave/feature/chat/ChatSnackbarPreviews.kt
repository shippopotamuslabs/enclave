package com.browntowndev.enclave.feature.chat

import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind

// ENC-1073 full-page gate previews: transcript + input + snackbar above input.
private fun chatSnackbarPreviewState(notice: ChatNotice): ChatUiState =
    ChatUiState(
        messages =
            listOf(
                ChatMessage(
                    id = "1",
                    chatId = "1",
                    role = MessageRole.User,
                    content =
                        ContentUi(
                            text =
                                "Can you walk me through the trade-offs of on-device versus cloud inference for a chat assistant, " +
                                    "especially around latency, privacy, and cost at scale? Keep it practical.",
                        ),
                    formattedTimestamp = "10:30 AM",
                ),
                ChatMessage(
                    id = "2",
                    chatId = "1",
                    role = MessageRole.User,
                    content =
                        ContentUi(
                            text =
                                "And if the cloud provider goes down mid-conversation, what should the app show the user? " +
                                    "I want a short, honest message with a way to retry without losing the thread.",
                        ),
                    formattedTimestamp = "10:31 AM",
                ),
            ),
        selectedModeModelName = "Gemma 4 E4B",
        isChatModelConfigured = true,
        pendingNotices = listOf(notice),
    )

private fun providerDownPreviewNotice(): ChatNotice =
    ChatNoticeMapper.noticeFor(
        id = 1L,
        kind = ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
        retryText = "And if the cloud provider goes down mid-conversation, what should the app show?",
    )

private fun usageExhaustedPreviewNotice(): ChatNotice =
    ChatNoticeMapper.noticeFor(
        id = 1L,
        kind = ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED,
        retryText = null,
    )

/**
 * Fake [SnackbarData] for previews/screenshots (ENC-1073): lets the frozen
 * first frame render the notice through the preview seam on [ChatScreen]
 * without the production host's enter animation.
 */
internal fun previewNoticeSnackbarData(
    notice: ChatNotice,
    onDismiss: () -> Unit = {},
): SnackbarData =
    object : SnackbarData {
        override val visuals: SnackbarVisuals =
            object : SnackbarVisuals {
                override val message: String = notice.message
                override val actionLabel: String? = null
                override val withDismissAction: Boolean = false
                override val duration: SnackbarDuration = SnackbarDuration.Long
            }

        override fun dismiss() = onDismiss()

        override fun performAction() = Unit
    }

@Composable
private fun ChatSnackbarPreview(notice: ChatNotice) {
    ChatScreen(
        uiState = chatSnackbarPreviewState(notice),
        previewNoticeSnackbarData = previewNoticeSnackbarData(notice),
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

@Preview(showBackground = true, name = "Chat screen snackbar provider-down — light")
@Composable
fun PreviewChatSnackbarProviderDownLight() {
    EnclaveTheme(darkTheme = false) {
        ChatSnackbarPreview(providerDownPreviewNotice())
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF000000, name = "Chat screen snackbar provider-down — dark")
@Composable
fun PreviewChatSnackbarProviderDownDark() {
    EnclaveTheme(darkTheme = true) {
        ChatSnackbarPreview(providerDownPreviewNotice())
    }
}

@Preview(showBackground = true, name = "Chat screen snackbar usage-exhausted — light")
@Composable
fun PreviewChatSnackbarUsageLight() {
    EnclaveTheme(darkTheme = false) {
        ChatSnackbarPreview(usageExhaustedPreviewNotice())
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF000000, name = "Chat screen snackbar usage-exhausted — dark")
@Composable
fun PreviewChatSnackbarUsageDark() {
    EnclaveTheme(darkTheme = true) {
        ChatSnackbarPreview(usageExhaustedPreviewNotice())
    }
}

