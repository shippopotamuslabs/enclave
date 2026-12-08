package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId

/**
 * ENC-424 shared-chat (deep link) entry goldens.
 *
 * The shared route renders through the same `ChatScreen` as Chat
 * (`SharedChatRoute` -> `HostedChatRoute` in ChatNavGraph, glass-host
 * wrapped by ENC-423) with `isReadOnly = true`: identical top-bar and
 * message-list chrome, no input dock in the bottomBar slot. Two scenes
 * pin the glass pair: hosted (the production wiring) and solid (no
 * glass host, Tonal only, where the top bar renders opaque in-flow).
 * Neo ignores the host per spec, so the hosted Neo renders double as
 * the solid evidence for that family.
 *
 * Robolectric goldens prove tint/translucency, not a real blur of
 * detailed content; the blur itself is exercised on device (ENC-423).
 */

@PreviewTest
@Preview(name = "SharedChat Tonal Light", showBackground = true)
@Composable
fun SharedChatHostedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SharedChatSample(useHost = true)
    }
}

@PreviewTest
@Preview(name = "SharedChat Tonal Dark", showBackground = true)
@Composable
fun SharedChatHostedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SharedChatSample(useHost = true)
    }
}

@PreviewTest
@Preview(name = "SharedChat Neo Light", showBackground = true)
@Composable
fun SharedChatHostedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SharedChatSample(useHost = true)
    }
}

@PreviewTest
@Preview(name = "SharedChat Neo Dark", showBackground = true)
@Composable
fun SharedChatHostedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SharedChatSample(useHost = true)
    }
}

@PreviewTest
@Preview(name = "SharedChat Tonal Solid Light", showBackground = true)
@Composable
fun SharedChatSolidTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SharedChatSample(useHost = false)
    }
}

@PreviewTest
@Preview(name = "SharedChat Tonal Solid Dark", showBackground = true)
@Composable
fun SharedChatSolidTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SharedChatSample(useHost = false)
    }
}

private val SharedChatSampleState =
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
                // blank in the preview harness (verified on ENC-423 record),
                // same constraint as the hosted Chat sample.
                ChatMessage(
                    id = MessageId("2"),
                    chatId = ChatId("1"),
                    role = MessageRole.User,
                    content = ContentUi(text = "Show me the shared chat"),
                    formattedTimestamp = "10:31 AM",
                ),
            ),
        selectedModeModelName = "Gemma 4 E4B",
        isReadOnly = true,
    )

@Composable
private fun SharedChatSample(useHost: Boolean) {
    val content: @Composable () -> Unit = {
        Box(modifier = Modifier.width(360.dp).height(640.dp)) {
            ChatScreen(
                uiState = SharedChatSampleState,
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
