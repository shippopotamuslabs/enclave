package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.feature.chat.components.InputBar
import dev.chrisbanes.haze.hazeSource

/**
 * ENC-423 glass chrome goldens for the chat route, in two scenes:
 *
 * - [ChatGlassScene]: the production `ChatTopBar` and `InputBar` overlaid on
 *   colored bands registered as the haze source (ENC-421 pattern). The Tonal
 *   solid pair has no glass host (in-flow solid bars); the TonalGlass pair
 *   wraps the scene in `EnclaveGlassHost` so both bars glaze over the bands;
 *   the Neo pair is hosted too, pinning the spec carve-out (glass disabled,
 *   bars stay opaque).
 * - [ChatScreenHostedSample]: the production `ChatScreen` under
 *   `EnclaveGlassHost` (the ChatNavGraph wiring) with two messages, both
 *   families x Light/Dark — Tonal exercises the overlay seam (list as haze
 *   source, measured top clearance), Neo renders the solid in-flow bar.
 *
 * Robolectric goldens prove tint/translucency, not a real blur of detailed
 * content; the blur itself is exercised on device.
 */

@PreviewTest
@Preview(name = "ChatGlass Tonal Light", showBackground = true)
@Composable
fun ChatGlassTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ChatGlassScene(useHost = false)
    }
}

@PreviewTest
@Preview(name = "ChatGlass Tonal Dark", showBackground = true)
@Composable
fun ChatGlassTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ChatGlassScene(useHost = false)
    }
}

@PreviewTest
@Preview(name = "ChatGlass Neo Light", showBackground = true)
@Composable
fun ChatGlassNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "ChatGlass Neo Dark", showBackground = true)
@Composable
fun ChatGlassNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "ChatGlass Tonal Glass Light", showBackground = true)
@Composable
fun ChatGlassTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ChatGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "ChatGlass Tonal Glass Dark", showBackground = true)
@Composable
fun ChatGlassTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ChatGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "ChatScreen Tonal Light", showBackground = true)
@Composable
fun ChatScreenHostedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ChatScreenHostedSample()
    }
}

@PreviewTest
@Preview(name = "ChatScreen Tonal Dark", showBackground = true)
@Composable
fun ChatScreenHostedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ChatScreenHostedSample()
    }
}

@PreviewTest
@Preview(name = "ChatScreen Neo Light", showBackground = true)
@Composable
fun ChatScreenHostedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatScreenHostedSample()
    }
}

@PreviewTest
@Preview(name = "ChatScreen Neo Dark", showBackground = true)
@Composable
fun ChatScreenHostedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatScreenHostedSample()
    }
}

@Composable
private fun ChatGlassScene(useHost: Boolean) {
    val content: @Composable () -> Unit = {
        Box(modifier = Modifier.width(360.dp).height(520.dp)) {
            val hazeState = if (useHost) rememberGlassHazeState() else null
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .then(if (hazeState != null) Modifier.hazeSource(state = hazeState) else Modifier),
            ) {
                Box(Modifier.fillMaxWidth().height(174.dp).background(Color(0xFFE5484D)))
                Box(Modifier.fillMaxWidth().height(174.dp).background(Color(0xFF3E63DD)))
                Box(Modifier.fillMaxWidth().height(172.dp).background(Color(0xFF30A46C)))
            }
            Column(modifier = Modifier.fillMaxSize()) {
                ChatTopBar(
                    selectedMode = ChatModeUi.FAST,
                    selectedModeModelName = "Gemma 4 E4B",
                    onMenuClick = {},
                    onNewChatClick = {},
                )
                Spacer(modifier = Modifier.weight(1f))
                ChatGlassInputBar()
            }
        }
    }
    if (useHost) {
        EnclaveGlassHost(content = content)
    } else {
        content()
    }
}

@Composable
private fun ChatGlassInputBar() {
    InputBar(
        modifier = Modifier.fillMaxWidth(),
        inputText = "Hello World",
        speechState = ChatSpeechStateUi.Idle,
        selectedImageUris = emptyList(),
        selectedFileName = null,
        isPhotoAttachmentEnabled = true,
        photoAttachmentMaxItems = 1,
        photoAttachmentDisabledReason = null,
        isGenerating = false,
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
    )
}

private val ChatScreenHostedSampleState =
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
                    content = ContentUi(text = "Show me the glass top bar"),
                    formattedTimestamp = "10:31 AM",
                ),
            ),
        selectedModeModelName = "Gemma 4 E4B",
    )

@Composable
private fun ChatScreenHostedSample() {
    EnclaveGlassHost {
        Box(modifier = Modifier.width(360.dp).height(640.dp)) {
            ChatScreen(
                uiState = ChatScreenHostedSampleState,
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
}
